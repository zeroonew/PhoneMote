// Android 蓝牙 H5 桥自测：仅读取 assets 副本，不运行网络 WebSocket。
const fs = require('fs');
const path = require('path');
const html = fs.readFileSync(path.join(__dirname, '..', 'android', 'bluetooth-hid', 'assets', 'index.html'), 'utf8');
const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];
require('assert').strictEqual((html.match(/id="p_volumeKeys"/g) || []).length, 1,
  '面板必须且只能包含一个手机音量键开关');

const mocks = `
const assert = require('assert');
const btCalls = [];
let mockHasLastHost = false;
let mockHosts = [];
let mockHitElement = null;
let mockKeyboardResult = true;
let mockKeyboardStatus = '等待输入';
let mockImmersive = false;
const btMock = {
  pair(){ btCalls.push(['pair']); }, settings(){ btCalls.push(['settings']); },
  connectLast(){ btCalls.push(['connectLast']); }, hasLastHost(){ return mockHasLastHost; },
  connectHost(address){ btCalls.push(['connectHost',address]); },
  getBondedHosts(){ return JSON.stringify(mockHosts); },
  setTouchOrientation(direction){ btCalls.push(['orientation',direction]); },
  setImmersiveMode(enabled){ mockImmersive = enabled; btCalls.push(['immersive',enabled]); },
  vibrate(strength){ btCalls.push(['vibrate',strength]); },
  setSystemBars(color,light){ btCalls.push(['theme',color,light]); },
  setVolumeKeysEnabled(enabled){ btCalls.push(['volumeKeys',enabled]); },
  getKeyboardStatus(){ return mockKeyboardStatus; },
  isConnected(){ return true; },
  mouseMove(x,y){ btCalls.push(['move',x,y]); }, click(x){ btCalls.push(['click',x]); },
  button(x){ btCalls.push(['button',x]); }, wheel(x){ btCalls.push(['wheel',x]); },
  hscroll(x){ btCalls.push(['hscroll',x]); }, zoom(x){ btCalls.push(['zoom',x]); },
  key(x){ btCalls.push(['key',x]); mockKeyboardStatus = mockKeyboardResult ? '按下/释放报告均已提交；协议=Report' : '发送失败：Android sendReport 返回 false；协议=Report'; return mockKeyboardResult; },
  combo(x){ btCalls.push(['combo',x]); mockKeyboardStatus = mockKeyboardResult ? '按下/释放报告均已提交；协议=Report' : '发送失败：Android sendReport 返回 false；协议=Report'; return mockKeyboardResult; },
  hotkey(x){ btCalls.push(['hotkey',x]); mockKeyboardStatus = mockKeyboardResult ? '按下/释放报告均已提交；协议=Report' : '发送失败：Android sendReport 返回 false；协议=Report'; return mockKeyboardResult; },
  text(x){ btCalls.push(['text',x]); const ok = mockKeyboardResult && !/[^\\x09\\x0A\\x0D\\x20-\\x7E]/.test(x); mockKeyboardStatus = ok ? '按下/释放报告均已提交；协议=Report' : '发送失败：字符或 HID 提交被拒绝；协议=Report'; return ok; },
  startSensors(){ btCalls.push(['sensorsStart']); }, stopSensors(){ btCalls.push(['sensorsStop']); }
};
function mkEl(tagName) {
  const el = {
    tagName:tagName || 'DIV', textContent:'', _innerHTML:'', value:'', style:{setProperty(name, value){ this[name] = String(value); }}, className:'', children:[], listeners:{}, dataset:{}, attributes:{},
    capturedPointers:[], releasedPointers:[],
    addEventListener(name, fn){ (this.listeners[name] || (this.listeners[name] = [])).push(fn); },
    setAttribute(name, value){ this.attributes[name] = String(value); },
    insertBefore(d){ this.children.unshift(d); },
    appendChild(d){ this.children.push(d); }, removeChild(){ this.children.pop(); },
    remove(){}, focus(){},
    setPointerCapture(id){ this.capturedPointers.push(id); },
    releasePointerCapture(id){ this.releasedPointers.push(id); },
    closest(selector){
      const classes = String(this.className || '').split(/\\s+/);
      if (selector === 'button') return this.tagName === 'BUTTON' ? this : null;
      if (selector === 'input') return this.tagName === 'INPUT' ? this : null;
      if (selector === '.kbd-shortcut') return classes.indexOf('kbd-shortcut') >= 0 ? this : null;
      if (selector === '.keyboard-sheet') return classes.indexOf('keyboard-sheet') >= 0 ? this : null;
      if (selector === '.dropdown') return classes.indexOf('dropdown') >= 0 ? this : null;
      if (selector === '[data-panel-toggle]') return this.attributes['data-panel-toggle'] !== undefined ? this : null;
      if (selector === '.kbd-key,.float-btn') return (classes.indexOf('kbd-key') >= 0 || classes.indexOf('float-btn') >= 0) ? this : null;
      if (selector === 'button,input,.dropdown,.keyboard-sheet') {
        return (this.tagName === 'BUTTON' || this.tagName === 'INPUT' || classes.indexOf('dropdown') >= 0 || classes.indexOf('keyboard-sheet') >= 0) ? this : null;
      }
      return null;
    }
  };
  Object.defineProperty(el, 'innerHTML', {
    get(){ return this._innerHTML; },
    set(v){ this._innerHTML = String(v); if (v === '') this.children = []; }
  });
  Object.defineProperty(el, 'firstChild', { get(){ return this.children[0] || null; } });
  Object.defineProperty(el, 'lastChild', { get(){ return this.children[this.children.length-1] || null; } });
  return el;
}
const __elems = {};
global.document = {
  title:'', getElementById: id => __elems[id] || (__elems[id] = mkEl()),
  addEventListener(){}, createElement: tag => mkEl(String(tag || 'div').toUpperCase()),
  body: mkEl('BODY'), activeElement:null,
  elementFromPoint(){ return mockHitElement; }
};
global.window = global;
window.innerWidth = 393; window.innerHeight = 852;
global.BT = btMock;
global.addEventListener = function(){};
global.removeEventListener = function(){};
global.location = { hostname: '' };
global.navigator = {};
const __storage = {};
global.localStorage = {
  getItem(key){ return Object.prototype.hasOwnProperty.call(__storage,key) ? __storage[key] : null; },
  setItem(key,value){ __storage[key] = String(value); },
  removeItem(key){ delete __storage[key]; }
};
`;

const tests = `
;(function runTests(){
  // CommonJS 中函数声明是模块局部绑定；同步浏览器的 window/全局函数别名后再测试。
  send = window.send;
  startOrient = window.startOrient;
  stopOrient = window.stopOrient;
  enableOrientation = window.enableOrientation;
  function clear() { btCalls.length = 0; }
  function inputCalls() {
    const names = ['move','click','button','wheel','hscroll','zoom','key','combo','hotkey','text'];
    return btCalls.filter(x => names.indexOf(x[0]) >= 0);
  }
  function vibrateCalls() { return btCalls.filter(x => x[0] === 'vibrate'); }
  function pointerEvent(id, x, y) {
    return { pointerId:id, clientX:x === undefined ? 0 : x, clientY:y === undefined ? 0 : y,
      preventDefault(){}, stopPropagation(){} };
  }
  function chordTarget(combo) {
    const panel = __elems.kbdRows.children[0];
    return panel && panel.children.find(x => x.keyAction && x.keyAction.combo === combo);
  }
  function ev(touches) {
    return { touches:touches.map(t => ({clientX:t[0],clientY:t[1]})),
      target:{tagName:'DIV',closest:()=>null}, preventDefault(){}, stopPropagation(){} };
  }
  assert.strictEqual(ws, null, '蓝牙页面不应创建 WebSocket');
  assert.strictEqual(__elems.row_game.style.display, 'none');
  assert.strictEqual(__elems.ipRow.children.length, 2);
  assert.strictEqual(__elems.ipRow.children[0].textContent, '配对');
  assert.strictEqual(__elems.ipRow.children[1].textContent, '切换');
  assert.ok(__elems.topbar.className.indexOf('bt-mode') >= 0);
  console.log('PASS 1: 无 WebSocket，连接/配对与切换入口相邻，驱动兼容开关隐藏');

  clear();
  assert.strictEqual(send({dx:20,dy:0}), false);
  assert.strictEqual(btCalls.length, 0, '未连接不得调用原生输入');
  assert.strictEqual(send({scroll:1}), false);
  assert.strictEqual(btCalls.length, 0, '未连接不得调用原生输入');
  console.log('PASS 2: 未连接安全丢弃，不产生原生输入消息');

  onBtState(3, '已连接'); clear();
  assert.strictEqual(send({dx:12,dy:-8,abs:1}), true);
  assert.deepStrictEqual(btCalls, [['move',12,-8]]);
  console.log('PASS 3: 位移路由蓝牙并忽略 abs 标志');

  clear(); send({btn:'left'}); send({btn:null}); send({click:'right'}); send({click:'middle'});
  assert.deepStrictEqual(btCalls, [['button','left'],['button',''],['click','right'],['click','middle']]);
  console.log('PASS 4: 按住/释放/点击映射正确，不产生孤立右键释放');

  clear(); send({scroll:1}); send({hscroll:-1}); send({zoom:1});
  assert.deepStrictEqual(btCalls, [['wheel',1],['hscroll',-1],['zoom',1]]);
  console.log('PASS 5: 滚轮、水平滚动、捏合缩放全部路由');

  clear(); send({key:'enter'}); send({combo:'ctrl+c'}); send({hotkey:'win_d'});
  assert.deepStrictEqual(btCalls, [['key','enter'],['combo','ctrl+c'],['hotkey','win_d']]);
  console.log('PASS 6: 特殊键、自定义热键、三指快捷键全部路由');

  clear(); closeAllPanels(); toggleKbd();
  function pressLiveKey(b) { b.listeners.pointerdown[0]({preventDefault(){},stopPropagation(){}}); }
  assert.strictEqual(__elems.kbdRows.children.length, 5);
  assert.strictEqual(document.activeElement, null, '实时键盘不得聚焦系统输入框');
  pressLiveKey(__elems.kbdRows.children[1].children[0]);
  pressLiveKey(__elems.kbdRows.children[3].children[0]);
  pressLiveKey(__elems.kbdRows.children[1].children[0]);
  pressLiveKey(__elems.kbdRows.children[3].children[0]);
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdRows.children[3].children[8]);
  pressLiveKey(__elems.kbdRows.children[4].children[1]);
  pressLiveKey(__elems.kbdRows.children[4].children[2]);
  assert.deepStrictEqual(inputCalls(), [['text','q'],['text','Q'],['text','!'],
    ['key','backspace'],['key','space'],['key','enter']]);
  assert.strictEqual(vibrateCalls().length, 8, '六次输入与两次 Shift 操作都应各产生一次震动');
  assert.strictEqual(kbdSendChar('中'), false); assert.strictEqual(kbdSendChar('中文'), false);
  assert.strictEqual(inputCalls().length, 6, '非 ASCII 或批量文本不得进入实时键码通道');
  assert.strictEqual(__elems.kbdInput, undefined, '旧预输入框必须移除');
  console.log('PASS 7: 自定义键盘逐键即时发送，Shift/符号页/退格/空格/回车可用且不唤起手机 IME');

  onBtState(2, '等待'); clear();
  assert.strictEqual(kbdSendChar('a'), false); assert.strictEqual(kbdNamedKey('enter','回车'), false);
  assert.strictEqual(btCalls.length, 0);
  onBtState(3, '已连接'); toggleKbd();
  console.log('PASS 8: 未连接时实时按键安全丢弃，无文本缓冲，关闭后不再发键');

  clear(); setMode('air');
  assert.deepStrictEqual(btCalls, [['orientation',0],['sensorsStart']]);
  assert.strictEqual(typeof calibrate, 'undefined', '手动校准函数必须删除');
  assert.strictEqual(__elems.calibBtn, undefined, '手动校准按钮必须删除');
  assert.strictEqual(__elems.zeroVal, undefined, '旧零点诊断项必须删除');
  onSensorVector(0,1,0);
  assert.ok(Math.abs(lastAlpha) < 1e-9); assert.ok(Math.abs(lastBeta) < 1e-9);
  assert.strictEqual(poseActive, true, '首个有效姿态应自动启用飞鼠');
  assert.deepStrictEqual(btCalls, [['orientation',0],['sensorsStart']], '自动起始姿态不得产生鼠标消息');
  clear(); freezeUntil = 0; touching = false; lastSend = 0;
  const directA=3*Math.PI/180;
  onSensorVector(-Math.sin(directA),Math.cos(directA),0);
  assert.ok(btCalls.some(x => x[0] === 'move'), '不点击任何额外按钮也应直接产生飞鼠位移');
  console.log('PASS 9: 切入飞鼠自动采用首个姿态，无需手动操作即可直接控制');

  const a=100*Math.PI/180, b=30*Math.PI/180;
  onSensorVector(-Math.sin(a)*Math.cos(b), Math.cos(a)*Math.cos(b), Math.sin(b));
  assert.ok(Math.abs(lastAlpha-100)<1e-6 && Math.abs(lastBeta-30)<1e-6);
  clear(); setMode('trackpad');
  assert.deepStrictEqual(btCalls, [['orientation',0],['sensorsStop']]);
  console.log('PASS 10: Android 向量与 Web alpha/beta 坐标互转一致，退出飞鼠停止传感器');

  setMode('air'); onSensorError('测试错误');
  assert.strictEqual(orientListening, false); assert.strictEqual(poseActive, false);
  assert.strictEqual(__elems.enableBtn.style.display, 'block');
  setMode('trackpad');
  console.log('PASS 11: 传感器错误可见、可重试且不留旧姿态状态');

  onBtState(3, '已连接'); clear(); resetTouch(); lastSend=0; dxAcc=0; dyAcc=0;
  onTouchStart(ev([[100,100]])); onTouchMove(ev([[120,100]])); onTouchEnd(ev([]));
  assert.deepStrictEqual(btCalls, [['move',50,0]]);
  console.log('PASS 12: 原触摸板手势无需 WebSocket 即可驱动蓝牙鼠标');

  dragHold='left'; floatHold.btnLeft=123; onBtState(2, '断开');
  assert.strictEqual(dragHold, null); assert.strictEqual(Object.keys(floatHold).length, 0);
  console.log('PASS 13: 断开连接清理页面按住状态，避免重连后卡键');

  onBtState(3, '已连接电脑，可直接控制，这是一段不应挤爆顶栏的长提示');
  assert.strictEqual(__elems.wsStatus.textContent, 'BT:已连接');
  onBtState(2, '等待电脑连接，请在电脑蓝牙设置中选择手机');
  assert.strictEqual(__elems.wsStatus.textContent, 'BT:待连接');
  assert.strictEqual(__elems.hint.textContent, '等待电脑连接，请在电脑蓝牙设置中选择手机');
  __elems.topbar.offsetHeight = 56;
  __elems.panel.style.display = 'block'; __elems.kbdBar.style.display = 'block'; kbdOpen = true;
  positionDropdowns();
  assert.strictEqual(__elems.touchArea.style.top, '56px');
  assert.strictEqual(__elems.panel.style.top, '56px');
  assert.strictEqual(__elems.kbdBar.style.top, undefined, '底部实时键盘不参与顶栏定位');
  closeAllPanels();
  console.log('PASS 14: 长提示不进入顶栏，普通面板跟随顶栏，实时键盘独立固定底部');

  mockHasLastHost = true; onBtState(2, '已记住上次电脑');
  const connectButton = __elems.ipRow.children[0];
  assert.strictEqual(connectButton.textContent, '连接');
  clear(); connectButton.listeners.click[0]();
  assert.deepStrictEqual(btCalls, [['connectLast']]);
  onBtState(3, '已连接'); assert.strictEqual(connectButton.textContent, '已连');
  clear(); connectButton.listeners.click[0]();
  assert.strictEqual(btCalls.filter(x => x[0] === 'connectLast' || x[0] === 'pair').length, 0,
    '已连接时点击状态只打开电脑列表，不重复连接');
  const switchButton = __elems.ipRow.children[1];
  assert.strictEqual(switchButton.textContent, '切换');
  clear(); switchButton.listeners.click[0]();
  assert.strictEqual(btCalls.length, 0, '切换只打开电脑列表，不直接重新配对');
  assert.strictEqual(__elems.panel.style.display, 'block');
  __elems.btPairNew.listeners.click[0]();
  assert.deepStrictEqual(btCalls, [['pair']]);
  console.log('PASS 15: 已记忆主机时一键回连，切换与配对并列，已连接时不重复发起');

  closeAllPanels(); togglePanel();
  assert.strictEqual(__elems.panel.style.display, 'block');
  toggleHk();
  assert.strictEqual(__elems.hkBar.style.display, 'block');
  assert.strictEqual(__elems.panel.style.display, 'none');
  toggleKbd();
  assert.strictEqual(__elems.kbdBar.style.display, 'flex');
  assert.strictEqual(__elems.hkBar.style.display, 'none');
  assert.strictEqual(kbdOpen, true);
  const insideKbd = {target:{closest:selector => selector === '.keyboard-sheet' ? {} : null}};
  assert.strictEqual(handleOutsidePanelEvent(insideKbd), false);
  const outside = {target:{closest:()=>null}};
  assert.strictEqual(handleOutsidePanelEvent(outside), true);
  assert.strictEqual(anyPanelOpen(), false); assert.strictEqual(kbdOpen, false);
  togglePanel();
  const inside = {target:{closest:selector => selector === '.dropdown' ? {} : null}};
  assert.strictEqual(handleOutsidePanelEvent(inside), false);
  assert.strictEqual(isPanelVisible('panel'), true); closeAllPanels();
  console.log('PASS 16: 顶层面板互斥，面板外事件关闭全部面板，面板内部操作不收起');

  setMode('air'); onBtState(3, '已连接'); onSensorVector(0,1,0); clear();
  assert.strictEqual(poseActive, true);
  assert.strictEqual(floatBtns.airLiftBtn.name, '暂停移动');
  onFloatDown(ev([[10,10]]), 'airLiftBtn');
  assert.strictEqual(airLifted, true);
  const liftA=35*Math.PI/180, liftB=20*Math.PI/180;
  onSensorVector(-Math.sin(liftA)*Math.cos(liftB),Math.cos(liftA)*Math.cos(liftB),Math.sin(liftB));
  flushMove();
  assert.strictEqual(inputCalls().length, 0, '暂停移动期间不得发送任何鼠标位移');
  assert.strictEqual(poseSentX, Math.round(poseVirX));
  assert.strictEqual(poseSentY, Math.round(poseVirY));
  onFloatUp(ev([]), 'airLiftBtn');
  assert.strictEqual(airLifted, false); assert.strictEqual(inputCalls().length, 0);
  freezeUntil = 0; touching = false; lastSend = 0;
  onSensorVector(-Math.sin(liftA)*Math.cos(liftB),Math.cos(liftA)*Math.cos(liftB),Math.sin(liftB));
  assert.strictEqual(btCalls.filter(x => x[0] === 'move').length, 0, '松开后同一姿态不得补偿性跳变');
  assert.strictEqual(dxAcc, 0); assert.strictEqual(dyAcc, 0);
  const resumeA=36*Math.PI/180;
  lastSend = 0;
  onSensorVector(-Math.sin(resumeA)*Math.cos(liftB),Math.cos(resumeA)*Math.cos(liftB),Math.sin(liftB));
  assert.ok(btCalls.some(x => x[0] === 'move'), '松开后新的手腕动作应恢复控制');
  setMode('trackpad');
  console.log('PASS 17: 按住“暂停移动”完全冻结，松开无跳变，退出模式清理按住状态');

  setMode('trackpad');
  setTouchDirection(0); assert.deepStrictEqual(mapTouchDelta(12,-8), [12,-8]);
  setTouchDirection(1); assert.deepStrictEqual(mapTouchDelta(12,-8), [8,12]);
  setTouchDirection(2); assert.deepStrictEqual(mapTouchDelta(12,-8), [-12,8]);
  setTouchDirection(3); assert.deepStrictEqual(mapTouchDelta(12,-8), [-8,-12]);
  assert.strictEqual(__elems.touchDirectionTexture, undefined, '中央四向罗盘必须彻底移除');
  setTouchDirection(1); onBtState(3, '已连接'); clear(); resetTouch(); lastTapTime=0; lastSend=0; dxAcc=0; dyAcc=0;
  onTouchStart(ev([[100,100]])); onTouchMove(ev([[120,100]])); onTouchEnd(ev([]));
  assert.deepStrictEqual(btCalls, [['move',0,50]]);
  setTouchDirection(0);
  assert.strictEqual(localStorage.getItem('pm_touch_direction'), '0');
  console.log('PASS 18: 四种握持方向映射在真实触摸链路中生效，中央罗盘不再存在');

  clear(); applyTheme('sage');
  assert.strictEqual(document.body.dataset.theme, 'sage');
  assert.strictEqual(__elems.themeName.textContent, '鼠尾草');
  assert.deepStrictEqual(btCalls[btCalls.length-1], ['theme','#0D1714',false]);
  applyTheme('porcelain');
  assert.strictEqual(document.body.dataset.theme, 'porcelain');
  assert.deepStrictEqual(btCalls[btCalls.length-1], ['theme','#E7EDF3',true]);
  assert.strictEqual(__elems.themeList.children.filter(x => x.className.indexOf('selected') >= 0).length, 1);
  applyTheme('not-a-theme'); assert.strictEqual(document.body.dataset.theme, 'midnight');
  console.log('PASS 19: 五套主题可即时切换，系统栏同步明暗，非法主题安全回退');

  setMode('air'); closeAllPanels(); toggleHk();
  assert.strictEqual(__elems.hkManage.textContent, '管理热键');
  assert.strictEqual(__elems.hkList.children[0].children[1].textContent, '设为悬浮');
  assert.ok(__elems.baseList.children[0].textContent.indexOf('取消悬浮') >= 0);
  __elems.hkManage.listeners.click[0]();
  assert.strictEqual(hkManaging, true);
  assert.strictEqual(__elems.hkManage.textContent, '完成管理');
  assert.ok(__elems.hkList.children[0].children[0].textContent.indexOf('删除 · ') === 0);
  assert.ok(__elems.hkManageHint.textContent.indexOf('取消悬浮') >= 0);
  __elems.hkManage.listeners.click[0](); closeAllPanels();
  console.log('PASS 20: 热键执行、设为/取消悬浮和删除管理文案明确，模式切换状态正确');

  setMode('air'); closeAllPanels();
  window.innerWidth = 393; window.innerHeight = 852;
  const posBtn = __elems.btnLeft; posBtn.style.left = '240px'; posBtn.style.top = '640px';
  localStorage.setItem('pm_pos_btnLeft', JSON.stringify({x:240,y:640}));
  toggleKbd();
  assert.strictEqual(posBtn.style.display, 'none');
  window.innerHeight = 500; handleViewportResize();
  assert.strictEqual(posBtn.style.left, '240px'); assert.strictEqual(posBtn.style.top, '640px');
  assert.strictEqual(localStorage.getItem('pm_pos_btnLeft'), JSON.stringify({x:240,y:640}));
  closeAllPanels();
  assert.strictEqual(posBtn.style.display, 'block');
  assert.strictEqual(posBtn.style.left, '240px'); assert.strictEqual(posBtn.style.top, '640px');
  document.activeElement = {tagName:'INPUT',type:'text'};
  window.innerHeight = 500; handleViewportResize();
  assert.strictEqual(posBtn.style.top, '640px', '热键表单 IME resize 也不得重写位置');
  document.activeElement = null; window.innerHeight = 852; handleViewportResize();
  setMode('trackpad');
  console.log('PASS 21: 实时键盘与原生输入框 resize 均不改写悬浮按钮位置，关闭后原样恢复');

  onBtState(3, '已连接'); setMode('air'); onSensorVector(0,1,0); clear();
  const secondA=4*Math.PI/180; lastSend=0; freezeUntil=0; touching=false;
  onSensorVector(-Math.sin(secondA),Math.cos(secondA),0);
  assert.ok(btCalls.some(x => x[0] === 'move'));
  setMode('trackpad'); setMode('air'); clear();
  const reentryA=70*Math.PI/180, reentryB=15*Math.PI/180;
  onSensorVector(-Math.sin(reentryA)*Math.cos(reentryB),Math.cos(reentryA)*Math.cos(reentryB),Math.sin(reentryB));
  assert.strictEqual(poseActive, true);
  assert.strictEqual(btCalls.length, 0, '重新进入时的新起始姿态不得产生跳变');
  onSensorVector(-Math.sin(reentryA)*Math.cos(reentryB),Math.cos(reentryA)*Math.cos(reentryB),Math.sin(reentryB));
  assert.strictEqual(btCalls.length, 0, '起始姿态保持不变时不应发送位移');
  setMode('trackpad');
  console.log('PASS 22: 重新进入飞鼠自动采用当前姿态，旧方向和低通余量不会残留');

  onBtState(3, '已连接'); closeAllPanels(); toggleKbd();
  P.haptic = 55; clear();
  assert.strictEqual(kbdSendChar('a'), true);
  assert.deepStrictEqual(inputCalls(), [['text','a']]);
  assert.deepStrictEqual(vibrateCalls(), [['vibrate',40]]);
  P.haptic = 0; clear(); kbdSendChar('b');
  assert.deepStrictEqual(inputCalls(), [['text','b']]);
  assert.strictEqual(vibrateCalls().length, 0, '强度为 0 时必须完全关闭震动');
  P.haptic = 55; clear(); send({dx:8,dy:4});
  assert.strictEqual(vibrateCalls().length, 0, '持续鼠标移动不得震动');
  console.log('PASS 23: 键盘震动力度可调、可关闭，持续移动不产生震动');

  clear(); renderLiveKeyboard();
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdRows.children[3].children[0]);
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdQuickActions.children[0]);
  assert.deepStrictEqual(inputCalls(), [['text','1'],['text','!'],['combo','ctrl+c']]);
  assert.strictEqual(__elems.kbdRows.children.length, 5, '数字排、三排字母与底部功能排应同时存在');
  console.log('PASS 24: 独立数字排、Shift 数字符号和键盘下方快捷操作可用');

  clear();
  const ctrlModifier = __elems.kbdModifiers.children[0];
  ctrlModifier.listeners.pointerdown[0](pointerEvent(11,10,10));
  assert.ok(kbdChord); assert.deepStrictEqual(kbdChord.modifiers, ['ctrl']);
  const copyTarget = chordTarget('ctrl+c');
  assert.ok(copyTarget); mockHitElement = copyTarget;
  ctrlModifier.listeners.pointermove[0](pointerEvent(11,120,120));
  assert.ok(copyTarget.className.indexOf('is-target') >= 0,
    copyTarget.className + '; pointers=' + (kbdChord ? Object.keys(kbdChord.pointers).join(',') : 'none') +
    '; hit=' + (mockHitElement === copyTarget) + '; closest=' + (mockHitElement.closest('.kbd-shortcut') === copyTarget));
  ctrlModifier.listeners.pointerup[0](pointerEvent(11,120,120));
  assert.deepStrictEqual(inputCalls(), [['combo','ctrl+c']]);
  assert.strictEqual(kbdChord, null); assert.strictEqual(__elems.kbdRows.children.length, 5);
  assert.deepStrictEqual(ctrlModifier.capturedPointers, [11]);
  assert.ok(ctrlModifier.releasedPointers.indexOf(11) >= 0);
  mockHitElement = null;
  console.log('PASS 25: 按住 Ctrl 滑动选择，抬起只原子执行一次目标组合键');

  clear();
  ctrlModifier.listeners.pointerdown[0](pointerEvent(12,10,10));
  ctrlModifier.listeners.pointerup[0](pointerEvent(12,400,700));
  assert.strictEqual(kbdChord, null); assert.strictEqual(inputCalls().length, 0);
  const altModifier = __elems.kbdModifiers.children[1];
  altModifier.listeners.pointerdown[0](pointerEvent(13,10,10));
  altModifier.listeners.pointercancel[0](pointerEvent(13,10,10));
  assert.strictEqual(kbdChord, null); assert.strictEqual(inputCalls().length, 0);
  const winModifier = __elems.kbdModifiers.children[3];
  winModifier.listeners.pointerdown[0](pointerEvent(14,10,10));
  closeAllPanels();
  assert.strictEqual(kbdChord, null); assert.strictEqual(inputCalls().length, 0);
  console.log('PASS 26: 空白抬起、pointercancel 和关闭键盘均安全取消，不误发组合键');

  toggleKbd(); clear();
  ctrlModifier.listeners.pointerdown[0](pointerEvent(21,10,10));
  const shiftModifier = __elems.kbdModifiers.children[2];
  shiftModifier.listeners.pointerdown[0](pointerEvent(22,40,10));
  assert.deepStrictEqual(kbdChord.modifiers, ['ctrl','shift']);
  const reopenTarget = chordTarget('ctrl+shift+t');
  assert.ok(reopenTarget); mockHitElement = reopenTarget;
  shiftModifier.listeners.pointerup[0](pointerEvent(22,150,150));
  assert.deepStrictEqual(inputCalls(), [['combo','ctrl+shift+t']]);
  assert.strictEqual(kbdChord, null); mockHitElement = null;
  console.log('PASS 27: 多指同时按住 Ctrl+Shift 可选择并执行多修饰键功能');

  clear(); winModifier.listeners.pointerdown[0](pointerEvent(31,10,10));
  assert.ok(kbdChord); onBtState(2, '断开');
  assert.strictEqual(kbdChord, null); assert.strictEqual(inputCalls().length, 0);
  onBtState(3, '已连接');
  console.log('PASS 28: 蓝牙断开会清理滑动组合键，不留下待发或卡住状态');

  closeAllPanels(); setMode('trackpad'); setTouchDirection(0); actualTouchOrientation = 0; resetTouch(); clear();
  assert.strictEqual(__elems.touchDirectionTexture, undefined);
  onTouchStart(ev([[100,100]]));
  assert.strictEqual(__elems.touchDirectionTexture, undefined, '触摸时也不得重建方向罗盘');
  touchMoved = true; onTouchEnd(ev([]));
  clear(); setTouchDirection(1);
  assert.deepStrictEqual(btCalls, [['orientation',1]]);
  actualTouchOrientation = 1;
  assert.deepStrictEqual(mapTouchDelta(12,-8), [12,-8], '原生旋转完成后不得二次旋转');
  actualTouchOrientation = 0;
  assert.deepStrictEqual(mapTouchDelta(12,-8), [8,12], '旋转过渡期间应补偿方向差值');
  setTouchDirection(0); actualTouchOrientation = 0;
  console.log('PASS 29: 中央罗盘保持移除，原生方向与触摸补偿不会重复旋转');

  closeAllPanels(); window.innerWidth = 852; window.innerHeight = 393;
  syncViewportOrientation(); toggleKbd();
  assert.ok(document.body.className.indexOf('is-landscape') >= 0);
  assert.ok(document.body.className.indexOf('kbd-open') >= 0);
  assert.strictEqual(__elems.kbdRows.children.length, 5);
  assert.strictEqual(mockImmersive, true, '横屏必须请求原生沉浸式');
  closeAllPanels(); window.innerWidth = 393; window.innerHeight = 852;
  syncViewportOrientation();
  assert.strictEqual(mockImmersive, false, '竖屏必须恢复系统栏');
  assert.ok(document.body.className.indexOf('is-landscape') < 0);
  console.log('PASS 30: 横屏键盘全屏状态类和竖屏半屏状态类可正确切换');

  closeAllPanels(); setMode('air'); toggleEditButtons();
  const layoutBtn = __elems.btnLeft; layoutBtn.style.left = '111px'; layoutBtn.style.top = '222px';
  assert.strictEqual(__elems.layoutEditBackdrop.style.display, 'block');
  assert.strictEqual(__elems.layoutEditStatus.textContent, '正在操作按钮');
  assert.strictEqual(__elems.hkBtn.disabled, true);
  assert.strictEqual(__elems.kbdBtn.disabled, true);
  assert.strictEqual(__elems.panelBtn.disabled, true);
  localStorage.removeItem('pm_pos_btnLeft');
  selectedBtn = 'btnLeft'; refreshBtnSelection();
  assert.strictEqual(__elems.layoutEditStatus.textContent, '正在操作按钮：左键');
  assert.strictEqual(handleLayoutOutsideEvent({target:{closest:()=>null}}), false);
  assert.strictEqual(editButtons, true, '空白操作不得退出布局编辑');
  assert.strictEqual(__elems.editBtn.textContent, '完成');
  assert.strictEqual(localStorage.getItem('pm_pos_btnLeft'), null, '空白操作不得保存并退出');
  btnSizes.btnLeft = 24;
  onTouchStart(ev([[100,100],[140,100]]));
  onTouchMove(ev([[100,100],[180,100]]));
  onTouchEnd(ev([]));
  assert.strictEqual(btnSizes.btnLeft, 48, '小按钮必须能在空白处双指放大');
  assert.strictEqual(editButtons, true, '双指放大后仍应留在布局编辑模式');
  assert.strictEqual(__elems.layoutEditBackdrop.style.display, 'block');
  finishLayoutEdit();
  assert.strictEqual(__elems.layoutEditBackdrop.style.display, 'none');
  assert.strictEqual(__elems.hkBtn.disabled, false);
  assert.deepStrictEqual(JSON.parse(localStorage.getItem('pm_pos_btnLeft')), {x:111,y:222});
  toggleEditButtons();
  const layoutButtonTarget = {target:{closest:s => s === 'button,input,.dropdown,.keyboard-sheet' ? {} : null}};
  assert.strictEqual(handleLayoutOutsideEvent(layoutButtonTarget), false);
  assert.strictEqual(editButtons, true);
  finishLayoutEdit(); setMode('trackpad');
  console.log('PASS 31: 布局编辑背景模糊且显示操作状态，空白不退出，小按钮可双指放大，仅完成保存退出');

  mockHosts = [
    {name:'电脑 A',address:'AA:BB:CC:DD:EE:01',last:true,connected:false},
    {name:'电脑 B',address:'AA:BB:CC:DD:EE:02',last:false,connected:false}
  ];
  closeAllPanels(); __elems.ipRow.children[1].listeners.click[0]();
  assert.strictEqual(__elems.btHostList.children.length, 2);
  assert.strictEqual(__elems.btHostCount.textContent, '2 台已配对设备');
  clear(); __elems.btHostList.children[1].listeners.click[0]();
  assert.deepStrictEqual(btCalls, [['connectHost','AA:BB:CC:DD:EE:02']]);
  clear(); __elems.btPairNew.listeners.click[0](); __elems.btSystemSettings.listeners.click[0]();
  assert.deepStrictEqual(btCalls, [['pair'],['settings']]);
  console.log('PASS 32: 已配对电脑可直接点名切换，配对新电脑和系统设置入口独立');

  onBtState(3, '已连接'); setMode('trackpad'); closeAllPanels();
  resetTouch(); lastTapTime = 0; lastSend = 0; P.haptic = 55; clear();
  onTouchStart(ev([[100,100]])); onTouchEnd(ev([]));
  assert.deepStrictEqual(inputCalls(), [['click','left']]);
  assert.deepStrictEqual(vibrateCalls(), [['vibrate',44]]);
  P.haptic = 0; resetTouch(); lastTapTime = 0; clear();
  onTouchStart(ev([[100,100]])); onTouchEnd(ev([]));
  assert.deepStrictEqual(inputCalls(), [['click','left']]);
  assert.strictEqual(vibrateCalls().length, 0); P.haptic = 55;
  console.log('PASS 33: 触摸板轻点点击有震动反馈，关闭强度后仅保留输入');

  onBtState(3, '已连接'); setMode('trackpad'); closeAllPanels(); toggleKbd();
  mockKeyboardResult = false; P.haptic = 55; clear();
  assert.strictEqual(kbdSendCombo('ctrl+c', '复制'), false);
  assert.deepStrictEqual(inputCalls(), [['combo','ctrl+c']]);
  assert.strictEqual(vibrateCalls().length, 0, '原生提交失败不得产生成功震动');
  assert.ok(__elems.lastTouch.textContent.indexOf('未提交') >= 0);
  assert.ok(__elems.keyboardStatus.textContent.indexOf('sendReport 返回 false') >= 0);
  mockKeyboardResult = true; clear();
  assert.strictEqual(kbdSendCombo('ctrl+c', '复制'), true);
  assert.deepStrictEqual(vibrateCalls(), [['vibrate',55]]);
  assert.ok(__elems.lastTouch.textContent.indexOf('已提交组合键') >= 0);
  assert.ok(__elems.lastTouch.textContent.indexOf('电脑是否响应') >= 0);
  closeAllPanels(); mockKeyboardResult = false; clear();
  assert.strictEqual(fireHotkey(0), false);
  assert.strictEqual(vibrateCalls().length, 0);
  assert.ok(__elems.lastTouch.textContent.indexOf('热键未提交') >= 0);
  mockKeyboardResult = true;
  console.log('PASS 34: 键盘与热键读取真实提交结果，失败不震动，成功仅宣称已提交');

  setMode('trackpad'); setTouchDirection(1); clear(); setMode('air');
  assert.deepStrictEqual(btCalls.filter(x => x[0] === 'orientation'), [['orientation',0]]);
  assert.strictEqual(touchDirection, 1, '飞鼠不得覆盖滑动模式保存的方向');
  clear(); assert.strictEqual(setTouchDirection(3), false);
  assert.strictEqual(btCalls.filter(x => x[0] === 'orientation').length, 0);
  setMode('trackpad');
  assert.deepStrictEqual(btCalls.filter(x => x[0] === 'orientation'), [['orientation',1]]);
  setTouchDirection(0);
  console.log('PASS 35: 飞鼠始终正向，返回滑动模式恢复原方向且不被飞鼠改写');

  setMode('trackpad'); renderHotkeys();
  assert.strictEqual(__elems.editBtn.style.display, 'none');
  assert.strictEqual(toggleEditButtons(), false);
  assert.strictEqual(editButtons, false);
  assert.strictEqual(__elems.floatManagementSection.style.display, 'none');
  assert.strictEqual(__elems.hkList.children[0].children.length, 1);
  assert.ok(__elems.hkList.children[0].className.indexOf('single') >= 0);
  const floatCount = hkfloats.length;
  assert.strictEqual(makeHkFloat('不应创建', 'ctrl+b'), false);
  assert.strictEqual(hkfloats.length, floatCount);
  setMode('air');
  assert.strictEqual(__elems.editBtn.style.display, 'block');
  assert.strictEqual(__elems.floatManagementSection.style.display, 'block');
  assert.strictEqual(__elems.hkList.children[0].children.length, 2);
  setMode('trackpad');
  console.log('PASS 36: 仅飞鼠可管理悬浮布局，滑动模式保留热键执行与管理');

  assert.strictEqual(BASE_BTNS.btnMiddle.key, 'wheel');
  assert.strictEqual(BASE_BTNS.btnMiddle.name, '滚轮');
  assert.ok(WHEEL_STICK_MARKUP.indexOf('wheel-rail') >= 0);
  assert.ok(WHEEL_STICK_MARKUP.indexOf('wheel-chevron wheel-up') >= 0);
  assert.ok(WHEEL_STICK_MARKUP.indexOf('wheel-chevron wheel-down') >= 0);
  assert.strictEqual(WHEEL_STICK_MARKUP.split('<i></i>').length - 1, 3, '中央拨轮必须有三道滚花');
  assert.strictEqual(__elems.btnMiddle.innerHTML, WHEEL_STICK_MARKUP, '初始化必须生成完整胶囊摇杆');
  assert.deepStrictEqual(getFloatButtonSize('btnMiddle'), {width:48,height:84});
  assert.strictEqual(__elems.btnMiddle.style.width, '48px');
  assert.strictEqual(__elems.btnMiddle.style.height, '84px');
  assert.strictEqual(__elems.btnMiddle.attributes['data-direction'], 'neutral');
  assert.strictEqual(parseFloat(__elems.btnMiddle.style['--wheel-fill']), 0);
  assert.strictEqual(defaultBtnPos('btnMiddle').y + 84, defaultBtnPos('btnLeft').y + 48, '滚轮与左键默认底边对齐');
  assert.strictEqual(wheelStickRate(0), 0);
  assert.strictEqual(wheelStickRate(WHEEL_STICK_DEADZONE), 0);
  assert.ok(wheelStickRate(-20) < 0, '上拖必须产生向上滚动的负协议值');
  assert.ok(wheelStickRate(20) > 0, '下拖必须产生向下滚动的正协议值');
  assert.ok(Math.abs(wheelStickRate(-60)) > Math.abs(wheelStickRate(-20)), '上拖越远速度越快');
  assert.ok(wheelStickRate(60) > wheelStickRate(20), '下拖越远速度越快');
  assert.strictEqual(wheelStickRate(-999), -WHEEL_STICK_MAX_RATE);
  assert.strictEqual(wheelStickRate(999), WHEEL_STICK_MAX_RATE);
  console.log('PASS 37: 胶囊滚轮包含轨道/双向箭头/三道滚花，默认 48×84，滚动速率逻辑不变');

  onBtState(3, '已连接'); setMode('air'); clear();
  const wheelButton = __elems.btnMiddle;
  const wheelLeft = wheelButton.style.left, wheelTop = wheelButton.style.top;
  onFloatDown(ev([[200,400]]), 'btnMiddle');
  assert.ok(wheelStick && wheelStick.id === 'btnMiddle');
  onFloatMove(ev([[320,400]]), 'btnMiddle');
  assert.strictEqual(wheelStick.offset, 0, '水平拖动不得改变滚轮偏移');
  assert.strictEqual(wheelButton.style.left, wheelLeft);
  assert.strictEqual(wheelButton.style.top, wheelTop, '普通模式不得移动悬浮按钮位置');
  wheelStick.lastTime = 1000; tickWheelStick(1100);
  assert.strictEqual(inputCalls().length, 0, '中心或纯水平拖动不得滚动');
  onFloatMove(ev([[320,320]]), 'btnMiddle');
  assert.strictEqual(wheelStick.offset, -WHEEL_STICK_RANGE);
  assert.ok(parseFloat(wheelButton.style['--wheel-offset']) < 0, '摇杆视觉应向上偏移');
  assert.ok(parseFloat(wheelButton.style['--wheel-fill']) > 0, '上拖应显示轨道填充');
  assert.strictEqual(wheelButton.attributes['data-direction'], 'up', '上拖只能进入上滚视觉状态');
  wheelStick.lastTime = 2000; wheelStick.remainder = 0; tickWheelStick(2100);
  assert.deepStrictEqual(inputCalls(), [['wheel',-1]]);
  onFloatUp(ev([]), 'btnMiddle');
  assert.strictEqual(wheelStick, null);
  assert.strictEqual(parseFloat(wheelButton.style['--wheel-offset']), 0, '松手必须回中');
  assert.strictEqual(parseFloat(wheelButton.style['--wheel-fill']), 0, '松手必须清空轨道填充');
  assert.strictEqual(wheelButton.attributes['data-direction'], 'neutral');
  clear(); tickWheelStick(2200);
  assert.strictEqual(inputCalls().length, 0, '松手后不得继续滚动');

  onFloatDown(ev([[200,400]]), 'btnMiddle');
  onFloatMove(ev([[200,480]]), 'btnMiddle');
  assert.strictEqual(wheelButton.attributes['data-direction'], 'down', '下拖只能进入下滚视觉状态');
  wheelStick.lastTime = 3000; wheelStick.remainder = 0; tickWheelStick(3100);
  assert.deepStrictEqual(inputCalls(), [['wheel',1]]);
  onBtState(2, '断开');
  assert.strictEqual(wheelStick, null, '断连必须停止摇杆');
  assert.strictEqual(parseFloat(wheelButton.style['--wheel-offset']), 0);
  assert.strictEqual(parseFloat(wheelButton.style['--wheel-fill']), 0);
  assert.strictEqual(wheelButton.attributes['data-direction'], 'neutral');

  onBtState(3, '已连接'); setMode('air'); clear(); toggleEditButtons();
  onFloatDown(ev([[200,400]]), 'btnMiddle');
  onFloatMove(ev([[220,430]]), 'btnMiddle');
  assert.strictEqual(wheelStick, null, '布局编辑不得启动滚轮');
  assert.strictEqual(inputCalls().length, 0);
  assert.notStrictEqual(wheelButton.style.left, wheelLeft, '布局编辑仍可拖动滚轮按钮');
  onFloatUp(ev([]), 'btnMiddle'); finishLayoutEdit();
  setMode('air'); onFloatDown(ev([[200,400]]), 'btnMiddle');
  setMode('trackpad');
  assert.strictEqual(wheelStick, null, '退出飞鼠必须停止摇杆');
  console.log('PASS 38: 摇杆只响应上下拖动，方向状态与轨道填充同步，松手/断连/退模式全部复位');

  setMode('air');
  localStorage.setItem('pm_pos_btnMiddle', JSON.stringify({x:210,y:640}));
  localStorage.setItem('pm_size_btnMiddle', '48');
  bindFloatBtn('btnMiddle', defaultBtnPos('btnMiddle'));
  assert.strictEqual(wheelButton.style.left, '210px', '未越界的旧位置必须保留');
  assert.strictEqual(wheelButton.style.top, '640px', '未越界的旧位置必须保留');
  localStorage.setItem('pm_pos_btnMiddle', JSON.stringify({x:999,y:999}));
  bindFloatBtn('btnMiddle', defaultBtnPos('btnMiddle'));
  assert.strictEqual(wheelButton.style.left, String(window.innerWidth - 48) + 'px');
  assert.strictEqual(wheelButton.style.top, String(window.innerHeight - 84) + 'px', '旧正方形存档必须按 84px 新高度钳制');
  assert.strictEqual(unmakeFloat('btnMiddle'), undefined);
  assert.strictEqual(makeBaseFloat('btnMiddle'), true, '删除后必须允许重新添加滚轮');
  assert.strictEqual(__elems.btnMiddle.innerHTML, WHEEL_STICK_MARKUP, '重新添加必须重建胶囊结构');
  assert.strictEqual(__elems.btnMiddle.style.height, '84px');
  assert.strictEqual(__elems.btnMiddle.attributes['data-direction'], 'neutral');
  toggleEditButtons();
  onFloatDown(ev([[300,700]]), 'btnMiddle');
  onFloatMove(ev([[999,999]]), 'btnMiddle');
  assert.strictEqual(wheelButton.style.left, String(window.innerWidth - 48) + 'px');
  assert.strictEqual(wheelButton.style.top, String(window.innerHeight - 84) + 'px', '布局拖动不得让高摇杆超出底边');
  onFloatUp(ev([]), 'btnMiddle'); finishLayoutEdit();
  btnSizes.btnMiddle = 64; applyBtnSize();
  assert.strictEqual(wheelButton.style.width, '64px');
  assert.strictEqual(wheelButton.style.height, '112px', '缩放必须保持 1:1.75 宽高比');
  btnSizes.btnMiddle = 48; applyBtnSize();
  console.log('PASS 39: 旧位置保留/越界钳制、删后重加、布局拖动及缩放均使用真实滚轮高度');

  clear();
  assert.strictEqual(P.volumeKeys, false, '音量键控制电脑必须默认关闭');
  assert.strictEqual(__elems.p_volumeKeys.checked, false);
  assert.strictEqual(applyVolumeKeysSetting(false, false), false);
  assert.deepStrictEqual(btCalls, [['volumeKeys',false]], '页面初始化必须向原生层同步默认关闭状态');
  clear();
  __elems.p_volumeKeys.checked = true;
  __elems.p_volumeKeys.listeners.change[0]();
  assert.strictEqual(P.volumeKeys, true);
  assert.strictEqual(localStorage.getItem('pm_volumeKeys'), '1', '开启状态必须自动记忆');
  assert.deepStrictEqual(btCalls, [['volumeKeys',true]], '开启后必须立即通知 Android 原生层');
  assert.ok(__elems.lastTouch.textContent.indexOf('仅前台且蓝牙连接时生效') >= 0);
  clear();
  __elems.p_volumeKeys.checked = false;
  __elems.p_volumeKeys.listeners.change[0]();
  assert.strictEqual(P.volumeKeys, false);
  assert.strictEqual(localStorage.getItem('pm_volumeKeys'), '0');
  assert.deepStrictEqual(btCalls, [['volumeKeys',false]], '关闭后必须立即恢复手机音量键');
  console.log('PASS 40: 面板音量键开关默认关闭、自动记忆并实时同步原生层');

  function frameMul(a, b) {
    const out = new Array(9).fill(0);
    for (let row = 0; row < 3; row++) for (let col = 0; col < 3; col++) {
      for (let k = 0; k < 3; k++) out[row*3+col] += a[row*3+k] * b[k*3+col];
    }
    return out;
  }
  function frameRx(deg) { const a=deg*Math.PI/180,c=Math.cos(a),s=Math.sin(a); return [1,0,0,0,c,-s,0,s,c]; }
  function frameRy(deg) { const a=deg*Math.PI/180,c=Math.cos(a),s=Math.sin(a); return [c,0,s,0,1,0,-s,0,c]; }
  function frameRz(deg) { const a=deg*Math.PI/180,c=Math.cos(a),s=Math.sin(a); return [c,-s,0,s,c,0,0,0,1]; }
  function frameAxis(x,y,z,deg) {
    const len=Math.hypot(x,y,z); x/=len; y/=len; z/=len;
    const a=deg*Math.PI/180,c=Math.cos(a),s=Math.sin(a),t=1-c;
    return [t*x*x+c,t*x*y-s*z,t*x*z+s*y, t*y*x+s*z,t*y*y+c,t*y*z-s*x, t*z*x-s*y,t*z*y+s*x,t*z*z+c];
  }
  function feedFrame(r) { onSensorRotation.apply(null, r); }
  function assertFrame(actual, expected, message) {
    for (let i=0;i<9;i++) assert.ok(Math.abs(actual[i]-expected[i])<1e-6, message+' ['+i+']');
  }
  const previousAirSmooth = P.airSmooth;
  P.airSmooth = 1; P.airSens = 25;
  setMode('trackpad'); setMode('air'); onBtState(3, '已连接'); clear();
  const arbitraryBase = frameMul(frameAxis(0.3,-0.5,0.8,67), frameRz(-23));
  feedFrame(arbitraryBase);
  assert.strictEqual(poseActive, true); assertFrame(basePhoneRotation, arbitraryBase, '首个完整姿态必须建立局部基准');
  assert.strictEqual(inputCalls().length, 0, '建立局部基准不得移动光标');
  freezeUntil=0; touching=false; lastSend=0;
  feedFrame(frameMul(arbitraryBase, frameRz(-8)));
  assert.strictEqual(__elems.devVal.textContent, '8.0/0.0', '任意重力方向下都应使用手机局部 x/y 计算水平偏差');
  assert.deepStrictEqual(inputCalls(), [['move',200,0]]);
  clear();
  feedFrame(frameMul(frameMul(arbitraryBase, frameRz(-8)), frameRy(35)));
  assert.strictEqual(__elems.devVal.textContent, '8.0/0.0');
  assert.strictEqual(inputCalls().length, 0, '绕手机长轴滚转不得改变局部长轴指向或产生位移');
  rebasePhoneFrame(arbitraryBase, true); clear(); lastSend=0;
  feedFrame(frameMul(arbitraryBase, frameRx(6)));
  assert.strictEqual(__elems.devVal.textContent, '0.0/-6.0', '局部屏幕法线 z 分量应控制纵向方向');
  assert.deepStrictEqual(inputCalls(), [['move',0,-150]]);
  console.log('PASS 41: 任意空间姿态下采用手机局部 x/y/z，方向正确且长轴滚转保持不变');

  setMode('trackpad'); setMode('air'); onBtState(3, '已连接'); clear();
  const beforePause = frameMul(frameAxis(-0.2,0.7,0.4,39), frameRx(18));
  feedFrame(beforePause); lastSend=0; freezeUntil=0; touching=false;
  feedFrame(frameMul(beforePause, frameRz(-10)));
  assert.strictEqual(inputCalls().length, 1, '暂停前先建立非零内部位移');
  onFloatDown(ev([[10,10]]), 'airLiftBtn'); clear();
  const adjustedWrist = frameMul(frameAxis(0.6,0.2,-0.5,82), frameRy(-31));
  feedFrame(adjustedWrist); flushMove();
  assert.strictEqual(inputCalls().length, 0, '暂停期间调整手腕不得输出位移');
  assertFrame(basePhoneRotation, beforePause, '暂停期间只能记录最新姿态，不能提前重建');
  onFloatUp(ev([]), 'airLiftBtn');
  assert.strictEqual(airLifted, false); assert.strictEqual(inputCalls().length, 0, '松开重建不得发送反向补偿');
  assertFrame(basePhoneRotation, adjustedWrist, '松开瞬间必须以最新手腕姿态重建');
  assert.strictEqual(poseVirX, 0); assert.strictEqual(poseVirY, 0);
  assert.strictEqual(poseSentX, 0); assert.strictEqual(poseSentY, 0);
  assert.strictEqual(dxAcc, 0); assert.strictEqual(dyAcc, 0);
  feedFrame(adjustedWrist); flushMove();
  assert.strictEqual(inputCalls().length, 0, '重建后同一姿态必须保持光标原地');
  clear(); lastSend=0;
  feedFrame(frameMul(adjustedWrist, frameRx(5)));
  assert.deepStrictEqual(inputCalls(), [['move',0,-125]], '再次移动只能使用重建后的局部基准');
  setMode('trackpad'); P.airSmooth = previousAirSmooth;
  console.log('PASS 42: 暂停调整手腕、松开重建和再次移动全过程无跳变且不残留旧增量');

  console.log('ALL BLUETOOTH H5 TESTS PASSED: 42 groups');
  process.exit(0);
})();
`;

const buildDir = path.join(__dirname, '..', '.temp', 'tests');
fs.mkdirSync(buildDir, { recursive:true });
const combined = path.join(buildDir, 'bluetooth-ui.combined.js');
fs.writeFileSync(combined, mocks + js + tests);
require(combined);
