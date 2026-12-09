# -*- coding: utf-8 -*-
"""server.py 协议单元测试：用假 mouse/keyboard 替换真实注入，验证各消息的事件序列。"""
import asyncio
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'pc'))
import server
from pynput.mouse import Button
from pynput.keyboard import Key

EVENTS = []


class FakeMouse:
    _pos = (0, 0)

    @property
    def position(self):
        return self._pos

    @position.setter
    def position(self, pos):
        EVENTS.append(('position', pos))
        self._pos = pos

    def move(self, dx, dy):
        EVENTS.append(('move', dx, dy))

    def press(self, btn):
        EVENTS.append(('mpress', btn))

    def release(self, btn):
        EVENTS.append(('mrelease', btn))

    def scroll(self, dx, dy):
        EVENTS.append(('scroll', dx, dy))


class FakeKeyboard:
    def press(self, key):
        EVENTS.append(('kpress', key))

    def release(self, key):
        EVENTS.append(('krelease', key))

    def type(self, text):
        EVENTS.append(('type', text))


server.mouse = FakeMouse()
server.keyboard = FakeKeyboard()

PASS = 0
FAIL = 0


def check(name, data, expected):
    global PASS, FAIL
    EVENTS.clear()
    asyncio.run(server.handle_data(data))
    if EVENTS == expected:
        PASS += 1
        print('PASS %s' % name)
    else:
        FAIL += 1
        print('FAIL %s\n  期望: %s\n  实际: %s' % (name, expected, EVENTS))


check('移动', {'dx': 5, 'dy': -3}, [('move', 5, -3)])
check('仅dx', {'dx': 4}, [('move', 4, 0)])
check('左键点击', {'click': 'left'},
      [('mpress', Button.left), ('mrelease', Button.left)])
check('右键点击', {'click': 'right'},
      [('mpress', Button.right), ('mrelease', Button.right)])
check('中键点击', {'click': 'middle'},
      [('mpress', Button.middle), ('mrelease', Button.middle)])
check('非法click忽略', {'click': 'bad'}, [])
check('左键按住', {'btn': 'left'}, [('mpress', Button.left)])
check('右键按住', {'btn': 'right'}, [('mpress', Button.right)])
check('释放全部', {'btn': None},
      [('mrelease', Button.left), ('mrelease', Button.right)])
check('垂直滚轮取反', {'scroll': 2}, [('scroll', 0, -2)])
check('垂直滚轮负值', {'scroll': -3}, [('scroll', 0, 3)])
check('水平滚轮', {'hscroll': 3}, [('scroll', 3, 0)])
check('缩放=Ctrl+滚轮且顺序正确', {'zoom': 2},
      [('kpress', Key.ctrl), ('scroll', 0, 2), ('krelease', Key.ctrl)])
check('缩小', {'zoom': -1},
      [('kpress', Key.ctrl), ('scroll', 0, -1), ('krelease', Key.ctrl)])
check('alt_tab', {'hotkey': 'alt_tab'},
      [('kpress', Key.alt), ('kpress', Key.tab),
       ('krelease', Key.tab), ('krelease', Key.alt)])
check('win_tab', {'hotkey': 'win_tab'},
      [('kpress', Key.cmd), ('kpress', Key.tab),
       ('krelease', Key.tab), ('krelease', Key.cmd)])
check('win_d', {'hotkey': 'win_d'},
      [('kpress', Key.cmd), ('kpress', 'd'),
       ('krelease', 'd'), ('krelease', Key.cmd)])
check('未知hotkey忽略', {'hotkey': 'bad'}, [])
check('文字输入-英文', {'text': 'hello'}, [('type', 'hello')])
check('文字输入-中文', {'text': '你好世界'}, [('type', '你好世界')])
check('回车键', {'key': 'enter'},
      [('kpress', Key.enter), ('krelease', Key.enter)])
check('退格键', {'key': 'backspace'},
      [('kpress', Key.backspace), ('krelease', Key.backspace)])
check('Tab键', {'key': 'tab'},
      [('kpress', Key.tab), ('krelease', Key.tab)])
check('Esc键', {'key': 'esc'},
      [('kpress', Key.esc), ('krelease', Key.esc)])
check('未知key忽略', {'key': 'bad'}, [])
check('组合键ctrl+c', {'combo': 'ctrl+c'},
      [('kpress', Key.ctrl), ('kpress', 'c'), ('krelease', 'c'), ('krelease', Key.ctrl)])
check('组合键ctrl+shift+s', {'combo': 'ctrl+shift+s'},
      [('kpress', Key.ctrl), ('kpress', Key.shift), ('kpress', 's'),
       ('krelease', 's'), ('krelease', Key.shift), ('krelease', Key.ctrl)])
check('组合键win+d', {'combo': 'win+d'},
      [('kpress', Key.cmd), ('kpress', 'd'), ('krelease', 'd'), ('krelease', Key.cmd)])
check('组合键ctrl+enter', {'combo': 'ctrl+enter'},
      [('kpress', Key.ctrl), ('kpress', Key.enter), ('krelease', Key.enter), ('krelease', Key.ctrl)])
check('功能键f5', {'combo': 'f5'}, [('kpress', Key.f5), ('krelease', Key.f5)])
check('非法修饰键忽略', {'combo': 'bad+c'}, [])
check('非法键值忽略', {'combo': 'ctrl+notakey'}, [])
check('空combo忽略', {'combo': ''}, [])
import ctypes as _ct
_cx = _ct.windll.user32.GetSystemMetrics(0) // 2
_cy = _ct.windll.user32.GetSystemMetrics(1) // 2
check('双向校准光标居中', {'center': 1}, [('position', (_cx, _cy))])
check('复合消息 移动+点击', {'dx': 1, 'dy': 1, 'click': 'left'},
      [('move', 1, 1), ('mpress', Button.left), ('mrelease', Button.left)])

# 回归：左键短按后的释放绝不能附带右键 release（孤立 RIGHTUP 会触发 Windows 右键菜单）
check('空状态释放零事件', {'btn': None}, [])
check('左键按住-回归', {'btn': 'left'}, [('mpress', Button.left)])
check('左键释放不碰右键-回归', {'btn': None}, [('mrelease', Button.left)])
check('重复释放零事件', {'btn': None}, [])
check('右键按住-回归', {'btn': 'right'}, [('mpress', Button.right)])
check('右键释放不碰左键-回归', {'btn': None}, [('mrelease', Button.right)])
check('再次空释放零事件', {'btn': None}, [])

# 游戏兼容模式：mock 驱动与光标 API，避免真实移动测试机光标
server.get_cursor_pos = lambda: (1000, 500)
server.set_cursor_pos = lambda x, y: EVENTS.append(('setpos', x, y))
server.driver_init = lambda: False  # 未装驱动 -> 回退 SetCursorPos
check('游戏兼容-无驱动回退绝对定位', {'dx': 5, 'dy': -3, 'abs': 1}, [('setpos', 1005, 497)])
check('游戏兼容-abs为0仍相对移动', {'dx': 2, 'abs': 0}, [('move', 2, 0)])
check('游戏兼容-不带abs仍相对移动', {'dx': 4}, [('move', 4, 0)])
server.driver_init = lambda: True
server.driver_move = lambda dx, dy: EVENTS.append(('drvmove', dx, dy)) or True
check('游戏兼容-驱动优先注入', {'dx': 7, 'dy': 2, 'abs': 1}, [('drvmove', 7, 2)])
server.driver_move = lambda dx, dy: False
check('游戏兼容-驱动失败回退绝对定位', {'dx': 3, 'dy': 1, 'abs': 1}, [('setpos', 1003, 501)])

print('\n结果: %d 通过, %d 失败' % (PASS, FAIL))
sys.exit(1 if FAIL else 0)
