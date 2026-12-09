import asyncio
import ctypes
import json
import os
import functools
import socket
import ssl
import threading

from websockets import serve
from pynput.mouse import Controller, Button
from pynput.keyboard import Controller as KeyboardController, Key
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler

from cert_gen import ensure_cert

mouse = Controller()
keyboard = KeyboardController()
held_buttons = set()  # 当前由本服务注入且尚未释放的鼠标键 {'left','right'}


class POINT(ctypes.Structure):
    _fields_ = [('x', ctypes.c_long), ('y', ctypes.c_long)]


def get_cursor_pos():
    pt = POINT()
    ctypes.windll.user32.GetCursorPos(ctypes.byref(pt))
    return pt.x, pt.y


def set_cursor_pos(x, y):
    ctypes.windll.user32.SetCursorPos(int(x), int(y))


# ---- Interception 驱动注入（游戏兼容模式优先通道） ----
# 驱动级相对位移与物理鼠标同级，游戏的 Raw Input / DirectInput 可正常读取；
# API 常量与结构布局以官方 library/interception.h 为准。
class InterceptionMouseStroke(ctypes.Structure):
    _fields_ = [('state', ctypes.c_ushort), ('flags', ctypes.c_ushort),
                ('rolling', ctypes.c_short), ('x', ctypes.c_int),
                ('y', ctypes.c_int), ('information', ctypes.c_uint)]


_ic = None
_ic_ctx = None


def driver_init():
    """加载 interception.dll 并创建上下文；未安装驱动或加载失败返回 False。"""
    global _ic, _ic_ctx
    if _ic_ctx:
        return True
    try:
        dll = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'interception.dll')
        _ic = ctypes.CDLL(dll)
        _ic.interception_create_context.restype = ctypes.c_void_p
        _ic.interception_send.argtypes = [ctypes.c_void_p, ctypes.c_int,
                                          ctypes.POINTER(InterceptionMouseStroke), ctypes.c_uint]
        _ic.interception_send.restype = ctypes.c_int
        _ic.interception_destroy_context.argtypes = [ctypes.c_void_p]
        ctx = _ic.interception_create_context()
        if not ctx:
            _ic = None
            return False
        _ic_ctx = ctx
        return True
    except Exception:
        _ic = None
        _ic_ctx = None
        return False


def driver_move(dx, dy):
    """驱动级相对位移。device=INTERCEPTION_MOUSE(0)=11；移动时 state=0、flags=RELATIVE(0)。"""
    if not _ic_ctx:
        return False
    try:
        stroke = InterceptionMouseStroke(0, 0, 0, int(dx), int(dy), 0)
        return _ic.interception_send(_ic_ctx, 11, ctypes.byref(stroke), 1) == 1
    except Exception:
        return False


async def handle_data(data):
    """解析一条手机消息并注入鼠标/键盘。独立为 async 函数便于单元测试（测试时替换 mouse/keyboard 为假对象）。"""
    # 双向校准：光标移到主屏幕中心（SM_CXSCREEN/SM_CYSCREEN = 主屏宽高）
    if 'center' in data:
        try:
            w = ctypes.windll.user32.GetSystemMetrics(0)
            h = ctypes.windll.user32.GetSystemMetrics(1)
            mouse.position = (w // 2, h // 2)
        except Exception:
            pass

    # 移动帧
    if 'dx' in data or 'dy' in data:
        dx = data.get('dx', 0)
        dy = data.get('dy', 0)
        if data.get('abs'):
            # 游戏兼容模式：优先驱动级注入（Raw Input/DirectInput 游戏可读），
            # 未装驱动或注入失败则回退 SetCursorPos 绝对定位。
            moved = False
            try:
                if driver_init():
                    moved = driver_move(dx, dy)
            except Exception:
                moved = False
            if not moved:
                try:
                    x, y = get_cursor_pos()
                    set_cursor_pos(x + dx, y + dy)
                except Exception:
                    pass
        else:
            mouse.move(dx, dy)

    # 原子点击：press + 60ms + release。支持 left/right/middle
    if 'click' in data:
        btn = {'left': Button.left, 'right': Button.right, 'middle': Button.middle}.get(data['click'])
        if btn is not None:
            mouse.press(btn)
            await asyncio.sleep(0.06)
            mouse.release(btn)

    # 按住/释放（拖动手势：手机端长按或双击拖动时发送）
    # 只释放实际按住的键：对未按下的右键注入孤立 RIGHTUP，Windows 会在 WM_RBUTTONUP
    # 时直接弹出上下文菜单（无需先有 RIGHTDOWN），曾导致每次左键点击后都弹右键菜单。
    if 'btn' in data:
        b = data['btn']
        if b == 'left':
            mouse.press(Button.left)
            held_buttons.add('left')
        elif b == 'right':
            mouse.press(Button.right)
            held_buttons.add('right')
        elif b is None:
            if 'left' in held_buttons:
                mouse.release(Button.left)
            if 'right' in held_buttons:
                mouse.release(Button.right)
            held_buttons.clear()

    # 垂直滚轮（协议正值=向下，pynput 正值=向上，故取反）
    if 'scroll' in data:
        mouse.scroll(0, -data['scroll'])

    # 水平滚轮（双指左右滑动；pynput 第一参数为水平，正值=向右）
    if 'hscroll' in data:
        mouse.scroll(data['hscroll'], 0)

    # 捏合缩放 = Ctrl + 垂直滚轮（正值=张开=放大=向上滚）
    if 'zoom' in data:
        keyboard.press(Key.ctrl)
        try:
            mouse.scroll(0, data['zoom'])
        finally:
            keyboard.release(Key.ctrl)

    # 文字输入：手机系统输入法打字后整段发送（含中文）
    if 'text' in data:
        keyboard.type(str(data['text']))

    # 特殊键：回车/退格/Tab/Esc
    if 'key' in data:
        k = {'enter': Key.enter, 'backspace': Key.backspace,
             'tab': Key.tab, 'esc': Key.esc}.get(data['key'])
        if k is not None:
            keyboard.press(k)
            keyboard.release(k)

    # 自定义组合键：如 ctrl+c / ctrl+shift+s / win+d / f5 / ctrl+enter
    if 'combo' in data:
        parts = [p.strip().lower() for p in str(data['combo']).split('+') if p.strip()]
        if parts:
            mod_map = {'ctrl': Key.ctrl, 'shift': Key.shift, 'alt': Key.alt, 'win': Key.cmd}
            key_map = {'enter': Key.enter, 'tab': Key.tab, 'esc': Key.esc,
                       'del': Key.delete, 'delete': Key.delete, 'home': Key.home,
                       'end': Key.end, 'pgup': Key.page_up, 'pgdn': Key.page_down,
                       'space': Key.space, 'up': Key.up, 'down': Key.down,
                       'left': Key.left, 'right': Key.right}
            mods = []
            valid = True
            for p in parts[:-1]:
                m = mod_map.get(p)
                if m is None:
                    valid = False
                    break
                mods.append(m)
            key = None
            if valid:
                last = parts[-1]
                if last in key_map:
                    key = key_map[last]
                elif len(last) == 1 and last.isprintable():
                    key = last
                elif last.startswith('f') and last[1:].isdigit() and 1 <= int(last[1:]) <= 12:
                    key = getattr(Key, last)
            if valid and key is not None:
                for m in mods:
                    keyboard.press(m)
                keyboard.press(key)
                keyboard.release(key)
                for m in reversed(mods):
                    keyboard.release(m)

    # 三指快捷手势
    if 'hotkey' in data:
        h = data['hotkey']
        if h == 'alt_tab':
            keyboard.press(Key.alt)
            keyboard.press(Key.tab)
            keyboard.release(Key.tab)
            keyboard.release(Key.alt)
        elif h == 'win_tab':
            keyboard.press(Key.cmd)
            keyboard.press(Key.tab)
            keyboard.release(Key.tab)
            keyboard.release(Key.cmd)
        elif h == 'win_d':
            keyboard.press(Key.cmd)
            keyboard.press('d')
            keyboard.release('d')
            keyboard.release(Key.cmd)


def local_ip():
    """获取本机局域网 IP，用于提示用户在手机浏览器打开。"""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(('8.8.8.8', 80))
        ip = s.getsockname()[0]
    except Exception:
        ip = '127.0.0.1'
    finally:
        s.close()
    return ip


async def ws_handler(conn):
    """处理手机 WebSocket 连接，统计并转发消息到注入层。"""
    print('[连接] 手机已接入')
    stats = {'move': 0, 'btn': 0, 'scroll': 0}
    try:
        async for msg in conn:
            try:
                data = json.loads(msg)
            except (json.JSONDecodeError, TypeError):
                continue
            if 'dx' in data or 'dy' in data:
                stats['move'] += 1
                if stats['move'] % 30 == 1:
                    print('[移动] dx=%s dy=%s (累计%d帧)' % (data.get('dx', 0), data.get('dy', 0), stats['move']))
            if 'click' in data or 'btn' in data:
                stats['btn'] += 1
                print('[按键] %s (累计%d)' % (data.get('click') or data.get('btn'), stats['btn']))
            if 'scroll' in data or 'hscroll' in data or 'zoom' in data:
                stats['scroll'] += 1
                print('[滚轮/缩放] %s' % data)
            if 'hotkey' in data:
                print('[快捷键] %s' % data['hotkey'])
            await handle_data(data)
    except Exception as e:
        print('[断开] ' + str(e))
    else:
        print('[断开] 手机已断开')


async def main():
    import sys
    sys.stdout.reconfigure(line_buffering=True)
    ip = local_ip()
    here = os.path.dirname(os.path.abspath(__file__))
    web_dir = os.path.join(here, '..', 'phone')

    # 生成/加载自签名证书（含当前 IP 的 SAN）
    cert_path, key_path = ensure_cert(here, ip)
    ssl_ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ssl_ctx.load_cert_chain(cert_path, key_path)
    print('证书已加载: ' + cert_path)
    print('[驱动] Interception ' + ('可用，游戏兼容模式走驱动注入' if driver_init() else '未安装/不可用，游戏兼容模式将回退 SetCursorPos'))

    # HTTPS 服务：托管手机端页面，手机浏览器访问 https://<电脑IP>:8768/
    handler = functools.partial(SimpleHTTPRequestHandler, directory=web_dir)
    httpd = ThreadingHTTPServer(('0.0.0.0', 8768), handler)
    httpd.socket = ssl_ctx.wrap_socket(httpd.socket, server_side=True)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()

    print('=' * 46)
    print('PhoneMote 接收器已启动 (HTTPS/WSS)')
    print('手机浏览器打开:  https://' + ip + ':8768/')
    print('WebSocket 端口: wss://' + ip + ':8767')
    print('=' * 46)
    print('提示: 手机首次打开会提示证书不受信任，')
    print('      点"高级"->"继续前往"即可（自签名证书）')

    # 启动 WSS 服务器（websockets 16.x：serve 返回 None，需 await 后保持运行）
    server = await serve(ws_handler, '0.0.0.0', 8767, ssl=ssl_ctx)
    print('WebSocket 服务已就绪')
    await asyncio.Future()  # 永久运行


if __name__ == '__main__':
    asyncio.run(main())
