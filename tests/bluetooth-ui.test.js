// Android 蓝牙 H5 桥自测：仅读取 assets 副本，不运行网络 WebSocket。
const fs = require('fs');
const path = require('path');
const html = fs.readFileSync(path.join(__dirname, '..', 'android', 'bluetooth-hid', 'assets', 'index.html'), 'utf8');
const js = html.match(/<script>([\s\S]*?)<\/script>/)[1];

const mocks = `
const assert = require('assert');
const btCalls = [];
let mockHasLastHost = false;
const btMock = {
  pair(){ btCalls.push(['pair']); }, settings(){ btCalls.push(['settings']); },
  connectLast(){ btCalls.push(['connectLast']); }, hasLastHost(){ return mockHasLastHost; },
  setSystemBars(color,light){ btCalls.push(['theme',color,light]); },
  isConnected(){ return true; },
  mouseMove(x,y){ btCalls.push(['move',x,y]); }, click(x){ btCalls.push(['click',x]); },
  button(x){ btCalls.push(['button',x]); }, wheel(x){ btCalls.push(['wheel',x]); },
  hscroll(x){ btCalls.push(['hscroll',x]); }, zoom(x){ btCalls.push(['zoom',x]); },
  key(x){ btCalls.push(['key',x]); return true; },
  combo(x){ btCalls.push(['combo',x]); return true; },
  hotkey(x){ btCalls.push(['hotkey',x]); return true; },
  text(x){ btCalls.push(['text',x]); return !/[^\\x09\\x0A\\x0D\\x20-\\x7E]/.test(x); },
  startSensors(){ btCalls.push(['sensorsStart']); }, stopSensors(){ btCalls.push(['sensorsStop']); }
};
function mkEl() {
  const el = {
    textContent:'', _innerHTML:'', value:'', style:{}, className:'', children:[], listeners:{}, dataset:{}, attributes:{},
    addEventListener(name, fn){ (this.listeners[name] || (this.listeners[name] = [])).push(fn); },
    setAttribute(name, value){ this.attributes[name] = String(value); },
    insertBefore(d){ this.children.unshift(d); },
    appendChild(d){ this.children.push(d); }, removeChild(){ this.children.pop(); },
    remove(){}, focus(){}
  };
  Object.defineProperty(el, 'innerHTML', {
    get(){ return this._innerHTML; },
    set(v){ this._innerHTML = String(v); if (v === '') this.children = []; }
  });
  return el;
}
const __elems = {};
global.document = {
  title:'', getElementById: id => __elems[id] || (__elems[id] = mkEl()),
  addEventListener(){}, createElement: () => mkEl(), body: mkEl(), activeElement:null
};
global.window = global;
global.BT = btMock;
global.addEventListener = function(){};
global.removeEventListener = function(){};
global.location = { hostname: '' };
global.navigator = {};
`;

const tests = `
;(function runTests(){
  // CommonJS 中函数声明是模块局部绑定；同步浏览器的 window/全局函数别名后再测试。
  send = window.send;
  startOrient = window.startOrient;
  stopOrient = window.stopOrient;
  enableOrientation = window.enableOrientation;
  function clear() { btCalls.length = 0; }
  function ev(touches) {
    return { touches:touches.map(t => ({clientX:t[0],clientY:t[1]})),
      target:{tagName:'DIV',closest:()=>null}, preventDefault(){}, stopPropagation(){} };
  }
  assert.strictEqual(ws, null, '蓝牙页面不应创建 WebSocket');
  assert.strictEqual(__elems.row_game.style.display, 'none');
  assert.strictEqual(__elems.ipRow.children.length, 1);
  assert.strictEqual(__elems.ipRow.children[0].textContent, '配对');
  assert.ok(__elems.topbar.className.indexOf('bt-mode') >= 0);
  console.log('PASS 1: 无 WebSocket，紧凑顶栏仅保留配对，驱动兼容开关隐藏');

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
  assert.strictEqual(__elems.kbdRows.children.length, 4);
  assert.strictEqual(document.activeElement, null, '实时键盘不得聚焦系统输入框');
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdRows.children[2].children[0]);
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdRows.children[3].children[0]);
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  pressLiveKey(__elems.kbdRows.children[2].children[0]);
  pressLiveKey(__elems.kbdRows.children[0].children[0]);
  const symbolRows = __elems.kbdRows.children;
  pressLiveKey(symbolRows[2].children[symbolRows[2].children.length-1]);
  pressLiveKey(symbolRows[3].children[1]); pressLiveKey(symbolRows[3].children[2]);
  assert.deepStrictEqual(btCalls, [['text','q'],['text','Q'],['text','1'],['text','!'],
    ['key','backspace'],['key','space'],['key','enter']]);
  assert.strictEqual(kbdSendChar('中'), false); assert.strictEqual(kbdSendChar('中文'), false);
  assert.strictEqual(btCalls.length, 7, '非 ASCII 或批量文本不得进入实时键码通道');
  assert.strictEqual(__elems.kbdInput, undefined, '旧预输入框必须移除');
  console.log('PASS 7: 自定义键盘逐键即时发送，Shift/符号页/退格/空格/回车可用且不唤起手机 IME');

  onBtState(2, '等待'); clear();
  assert.strictEqual(kbdSendChar('a'), false); assert.strictEqual(kbdNamedKey('enter','回车'), false);
  assert.strictEqual(btCalls.length, 0);
  onBtState(3, '已连接'); toggleKbd();
  console.log('PASS 8: 未连接时实时按键安全丢弃，无文本缓冲，关闭后不再发键');

  clear(); setMode('air');
  assert.deepStrictEqual(btCalls, [['sensorsStart']]);
  assert.strictEqual(typeof calibrate, 'undefined', '手动校准函数必须删除');
  assert.strictEqual(__elems.calibBtn, undefined, '手动校准按钮必须删除');
  assert.strictEqual(__elems.zeroVal, undefined, '旧零点诊断项必须删除');
  onSensorVector(0,1,0);
  assert.ok(Math.abs(lastAlpha) < 1e-9); assert.ok(Math.abs(lastBeta) < 1e-9);
  assert.strictEqual(poseActive, true, '首个有效姿态应自动启用飞鼠');
  assert.deepStrictEqual(btCalls, [['sensorsStart']], '自动起始姿态不得产生鼠标消息');
  clear(); freezeUntil = 0; touching = false; lastSend = 0;
  const directA=3*Math.PI/180;
  onSensorVector(-Math.sin(directA),Math.cos(directA),0);
  assert.ok(btCalls.some(x => x[0] === 'move'), '不点击任何额外按钮也应直接产生飞鼠位移');
  console.log('PASS 9: 切入飞鼠自动采用首个姿态，无需手动操作即可直接控制');

  const a=100*Math.PI/180, b=30*Math.PI/180;
  onSensorVector(-Math.sin(a)*Math.cos(b), Math.cos(a)*Math.cos(b), Math.sin(b));
  assert.ok(Math.abs(lastAlpha-100)<1e-6 && Math.abs(lastBeta-30)<1e-6);
  clear(); setMode('trackpad');
  assert.deepStrictEqual(btCalls, [['sensorsStop']]);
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
  clear(); connectButton.listeners.click[0](); assert.strictEqual(btCalls.length, 0);
  const switchButton = __elems.params.children.find(x => x.textContent.indexOf('换电脑') >= 0);
  assert.ok(switchButton); switchButton.listeners.click[0]();
  assert.deepStrictEqual(btCalls, [['pair']]);
  console.log('PASS 15: 已记忆主机时顶部一键回连，换电脑入口独立且已连接时不重复发起');

  closeAllPanels(); togglePanel();
  assert.strictEqual(__elems.panel.style.display, 'block');
  toggleHk();
  assert.strictEqual(__elems.hkBar.style.display, 'block');
  assert.strictEqual(__elems.panel.style.display, 'none');
  toggleKbd();
  assert.strictEqual(__elems.kbdBar.style.display, 'block');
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
  assert.strictEqual(btCalls.length, 0, '暂停移动期间不得发送任何鼠标位移');
  assert.strictEqual(poseSentX, Math.round(poseVirX));
  assert.strictEqual(poseSentY, Math.round(poseVirY));
  onFloatUp(ev([]), 'airLiftBtn');
  assert.strictEqual(airLifted, false); assert.strictEqual(btCalls.length, 0);
  freezeUntil = 0; touching = false; lastSend = 0;
  onSensorVector(-Math.sin(liftA)*Math.cos(liftB),Math.cos(liftA)*Math.cos(liftB),Math.sin(liftB));
  assert.strictEqual(btCalls.length, 0, '松开后同一姿态不得补偿性跳变');
  assert.strictEqual(dxAcc, 0); assert.strictEqual(dyAcc, 0);
  const resumeA=36*Math.PI/180;
  lastSend = 0;
  onSensorVector(-Math.sin(resumeA)*Math.cos(liftB),Math.cos(resumeA)*Math.cos(liftB),Math.sin(liftB));
  assert.ok(btCalls.some(x => x[0] === 'move'), '松开后新的手腕动作应恢复控制');
  setMode('trackpad');
  console.log('PASS 17: 按住“暂停移动”完全冻结，松开无跳变，退出模式清理按住状态');

  setTouchDirection(0); assert.deepStrictEqual(mapTouchDelta(12,-8), [12,-8]);
  assert.strictEqual(__elems.touchDirectionTexture.dataset.direction, '0');
  assert.ok(__elems.touchDirectionTexture.style.transform.indexOf('rotate(0deg)') >= 0);
  setTouchDirection(1); assert.deepStrictEqual(mapTouchDelta(12,-8), [8,12]);
  assert.ok(__elems.touchDirectionTexture.style.transform.indexOf('rotate(90deg)') >= 0);
  setTouchDirection(2); assert.deepStrictEqual(mapTouchDelta(12,-8), [-12,8]);
  assert.ok(__elems.touchDirectionTexture.style.transform.indexOf('rotate(180deg)') >= 0);
  setTouchDirection(3); assert.deepStrictEqual(mapTouchDelta(12,-8), [-8,-12]);
  assert.strictEqual(__elems.touchDirectionTexture.dataset.direction, '3');
  assert.ok(__elems.touchDirectionTexture.style.transform.indexOf('rotate(270deg)') >= 0);
  setTouchDirection(1); onBtState(3, '已连接'); clear(); resetTouch(); lastTapTime=0; lastSend=0; dxAcc=0; dyAcc=0;
  onTouchStart(ev([[100,100]])); onTouchMove(ev([[120,100]])); onTouchEnd(ev([]));
  assert.deepStrictEqual(btCalls, [['move',0,50]]);
  setTouchDirection(0);
  console.log('PASS 18: 四种握持方向映射与方向纹理同步旋转，横屏方向在真实触摸链路中生效');

  clear(); applyTheme('sage');
  assert.strictEqual(document.body.dataset.theme, 'sage');
  assert.strictEqual(__elems.themeName.textContent, '鼠尾草');
  assert.deepStrictEqual(btCalls[btCalls.length-1], ['theme','#12221C',false]);
  applyTheme('porcelain');
  assert.strictEqual(document.body.dataset.theme, 'porcelain');
  assert.deepStrictEqual(btCalls[btCalls.length-1], ['theme','#F4F6F8',true]);
  assert.strictEqual(__elems.themeList.children.filter(x => x.className.indexOf('selected') >= 0).length, 1);
  applyTheme('not-a-theme'); assert.strictEqual(document.body.dataset.theme, 'midnight');
  console.log('PASS 19: 五套主题可即时切换，系统栏同步明暗，非法主题安全回退');

  closeAllPanels(); toggleHk();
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
  toggleKbd();
  assert.strictEqual(posBtn.style.display, 'none');
  window.innerHeight = 500; handleViewportResize();
  assert.strictEqual(posBtn.style.left, '240px'); assert.strictEqual(posBtn.style.top, '640px');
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

  console.log('ALL BLUETOOTH H5 TESTS PASSED: 22 groups');
  process.exit(0);
})();
`;

const buildDir = path.join(__dirname, '..', '.temp', 'tests');
fs.mkdirSync(buildDir, { recursive:true });
const combined = path.join(buildDir, 'bluetooth-ui.combined.js');
fs.writeFileSync(combined, mocks + js + tests);
require(combined);
