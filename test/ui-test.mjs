// UI smoke test: runs web/app.js inside jsdom against the built core.wasm
// and a fake PodAndroid bridge. Run: node test/ui-test.mjs
// (jsdom resolution: JSDOM_PATH → test/node_modules/jsdom → node_modules/jsdom)
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

function loadJsdom() {
  const candidates = [
    process.env.JSDOM_PATH,
    'jsdom',
    path.join(root, 'test/node_modules/jsdom'),
    path.join(root, 'node_modules/jsdom'),
  ].filter(Boolean);
  for (const c of candidates) {
    try {
      return require(c).JSDOM;
    } catch (e) {
      // try the next candidate
    }
  }
  console.error('jsdom not found: run "npm i jsdom" in test/ or set JSDOM_PATH');
  process.exit(2);
}
const JSDOM = loadJsdom();

const wasmBytes = fs.readFileSync(path.join(root, 'web/core.wasm'));
const appJs = fs.readFileSync(path.join(root, 'web/app.js'), 'utf8');
const html = fs.readFileSync(path.join(root, 'web/index.html'), 'utf8');

const dom = new JSDOM(html, { url: 'https://podbridge.local/', runScripts: 'outside-only' });
const { window } = dom;
const { document } = window;

window.TextEncoder = TextEncoder;
window.TextDecoder = TextDecoder;
window.fetch = async (url) => {
  assert.equal(String(url), 'core.wasm');
  return { arrayBuffer: async () => wasmBytes.buffer.slice(wasmBytes.byteOffset, wasmBytes.byteOffset + wasmBytes.byteLength) };
};

const prefs = new Map();
const sent = [];
const calls = { connect: [], media: [], popup: [], notify: [], openPage: [], callActions: [], alerts: [], keepAlive: [], disconnect: 0, scanStarts: 0 };

const mock = {
  appVersion: () => '0.1.0-test',
  platformInfo: () => JSON.stringify({
    sdk: 37, release: '17', manufacturer: 'Xiaomi', model: '25001', hyperos: true, bluetooth: true,
    overlay: true, notificationAccess: false, batteryIgnored: true,
  }),
  hasPermission: () => true,
  requestPermissions: () => { calls.permissionsRequested = true; },
  bondedDevices: () => JSON.stringify([
    { name: 'AirPods Pro', address: 'AA:BB:CC:DD:EE:FF', airpods: true },
    { name: 'REDMI Buds 6 Pro', address: '00:BB:43:79:0E:F4', airpods: false },
    { name: 'Xiaomi Watch S3 CA4A', address: 'C4:57:81:08:CA:4A', airpods: false },
  ]),
  connect: (a) => calls.connect.push(a),
  send: (h) => sent.push(h),
  disconnect: () => { calls.disconnect++; },
  startScan: () => { calls.scanStarts++; },
  stopScan: () => {},
  showPopup: (json) => calls.popup.push(JSON.parse(json)),
  notifyState: (t, x) => calls.notify.push([t, x]),
  clearNotification: () => {},
  media: (a) => calls.media.push(a),
  getPref: (k) => (prefs.has(k) ? prefs.get(k) : null),
  setPref: (k, v) => prefs.set(k, v),
  removePref: (k) => prefs.delete(k),
  openPage: (w, p) => calls.openPage.push([w, p]),
  callAction: (a) => { calls.callActions.push(a); return true; },
  alert: (t, x) => { calls.alerts.push([t, x]); },
  keepAlive: (on) => { calls.keepAlive.push(on); },
};
window.PodAndroid = mock;

const tick = (ms = 40) => new Promise((r) => setTimeout(r, ms));
const byId = (id) => document.getElementById(id);
const click = (sel) => {
  const el = document.querySelector(sel);
  assert.ok(el, `missing element ${sel}`);
  el.dispatchEvent(new window.MouseEvent('click', { bubbles: true }));
};
const change = (sel, mutate) => {
  const el = document.querySelector(sel);
  assert.ok(el, `missing element ${sel}`);
  mutate(el);
  el.dispatchEvent(new window.Event('change', { bubbles: true }));
};

let passed = 0;
async function check(name, fn) {
  await fn();
  passed++;
  console.log(`ok ${passed} - ${name}`);
}

window.eval(appJs);
await tick(120);

await check('boot renders the three tabs on the device page', () => {
  assert.equal(document.querySelector('.brand').textContent, 'PodBridge');
  assert.equal(document.querySelectorAll('.tab').length, 3);
  assert.ok(document.querySelector('.tab.on').textContent === '设备');
  assert.ok(document.body.textContent.includes('未连接'));
  assert.equal(calls.connect.length, 0, 'no saved address → no auto connect');
});

await check('connect tab lists paired devices and connects', async () => {
  click('[data-act="tab"][data-tab="connect"]');
  assert.ok(document.body.textContent.includes('AirPods Pro'));
  assert.ok(document.body.textContent.includes('L2CAP PSM 0x1001'));
  assert.ok(document.body.textContent.includes('Android 17'));
  // Non-Apple devices are hidden by default; the toggle reveals them.
  assert.ok(!document.body.textContent.includes('REDMI Buds'), 'non-Apple devices hidden');
  assert.ok(document.body.textContent.includes('已授权'));
  click('[data-act="toggleAllDevices"]');
  assert.ok(document.body.textContent.includes('REDMI Buds'));
  assert.ok(document.body.textContent.includes('非 AirPods'));
  click('[data-act="toggleAllDevices"]');
  assert.ok(!document.body.textContent.includes('REDMI Buds'));
  click('[data-act="connect"]');
  assert.deepEqual(calls.connect, ['AA:BB:CC:DD:EE:FF']);
  assert.ok(document.body.textContent.includes('正在连接…'));
  assert.ok(document.querySelector('[data-act="cancelConnect"]'), 'cancel button while connecting');
});

await tick(20);

await check('onOpen sends the startup sequence and starts scanning', async () => {
  window.__podNative.onOpen();
  await tick(60);
  assert.ok(sent.includes('00000400010002000000000000000000'), 'handshake sent first');
  assert.equal(sent[0], '00000400010002000000000000000000');
  assert.equal(prefs.get('set.popup'), undefined, 'unset prefs use defaults');
  assert.equal(calls.scanStarts, 1);
  await tick(10);
});

await check('ear detection drives the media bridge', () => {
  window.__podNative.onPacket('0400040006000000'); // both in ear, first report
  assert.deepEqual(calls.media, [], 'first report carries no action');
  window.__podNative.onPacket('0400040006000101'); // both removed
  assert.deepEqual(calls.media, ['pause']);
  click('[data-act="tab"][data-tab="device"]');
  assert.ok(document.body.textContent.includes('未入耳'));
  window.__podNative.onPacket('0400040006000000'); // both back in
  assert.deepEqual(calls.media, ['pause', 'play']);
  assert.ok(document.body.textContent.includes('双耳入耳'));
});

await check('battery and listening mode round trip through the UI', () => {
  window.__podNative.onPacket('04000400040003020164020104016301010801110201');
  assert.ok(document.body.textContent.includes('100%'));
  assert.ok(document.body.textContent.includes('充电盒'));
  assert.ok(document.body.textContent.includes('17%'));

  // The accessory reports a listening mode and conversation awareness.
  window.__podNative.onPacket('0400040009000D01000000');
  window.__podNative.onPacket('0400040009002801000000');
  assert.equal(document.querySelector('[data-input="toggle"][data-key="40"]').checked, true);

  click('[data-act="mode"][data-key="anc"]');
  assert.ok(sent.includes('0400040009000D02000000'));
  assert.ok(document.querySelector('[data-act="mode"][data-key="anc"]').classList.contains('on'));

  change('[data-input="toggle"][data-key="40"]', (el) => { el.checked = false; });
  assert.ok(sent.includes('0400040009002802000000'));
});

await check('rename, eq and tone go out as the right frames', () => {
  click('[data-act="renameOpen"]');
  const input = document.querySelector('[data-input="rename"]');
  assert.ok(input, 'rename sheet open');
  input.value = 'Pods';
  click('[data-act="renameSave"]');
  assert.ok(sent.includes('040004001A00010400506F6473'), 'rename frame');
  assert.equal(prefs.get('device.name'), 'Pods');
  assert.ok(document.body.textContent.includes('Pods'));

  // EQ lives on the settings tab and only renders once the accessory reported an EQ state.
  window.__podNative.onPacket('04000400630005000102324650');
  click('[data-act="tab"][data-tab="settings"]');
  change('[data-input="eq-enable"]', (el) => { el.checked = true; });
  change('[data-input="eq-low"]', (el) => { el.value = '70'; });
  click('[data-act="eqApply"]');
  assert.ok(sent.some((h) => h.startsWith('04000400630005000102')), 'eq frame sent');
  assert.ok(sent.includes('04000400630005000102464650'), 'eq with low=70 mid=70 high=80');
});

await check('settings page opens HyperOS pages and stores app toggles', () => {
  if (!document.body.textContent.includes('HyperOS 4 权限引导')) click('[data-act="tab"][data-tab="settings"]');
  assert.ok(document.body.textContent.includes('HyperOS 4 权限引导'));
  click('[data-act="page"][data-what="hyperos"][data-pid="1625"]');
  click('[data-act="page"][data-what="hyperos"][data-pid="2297"]');
  click('[data-act="page"][data-what="autostart"][data-pid="1624"]');
  assert.deepEqual(calls.openPage, [['hyperos', 1625], ['hyperos', 2297], ['autostart', 1624]]);

  change('[data-input="set"][data-key="autoConnect"]', (el) => { el.checked = false; });
  assert.equal(prefs.get('set.autoConnect'), '0');
  change('[data-input="set"][data-key="earAuto"]', (el) => { el.checked = false; });
  assert.equal(prefs.get('set.earAuto'), '0');

  // With ear automation off, ear detection no longer calls the media bridge.
  const before = calls.media.length;
  window.__podNative.onPacket('0400040006000101');
  window.__podNative.onPacket('0400040006000000');
  assert.equal(calls.media.length, before);
});

await check('new AACP controls render and send', () => {
  // Device information turns on Pro 2 capabilities (head gestures etc.).
  const infoFields = ['AirPods Pro', 'A3048', 'Apple Inc.', 'TESTSERIAL01', '1.2.3.4',
    '1.2.3.4', '1.0.0', 'com.apple.accessory.updater.app.test', 'LEFTSERIAL01', 'RIGHTSERIAL01', '7654321'];
  const infoStr = Buffer.from(infoFields.join('\0') + '\0', 'utf8');
  const body = Buffer.concat([
    Buffer.from([0x1d, 0x00, 0x00, infoStr.length & 0xff, infoStr.length >> 8, 0x04, 0x00]),
    infoStr,
  ]);
  window.__podNative.onPacket(Buffer.concat([Buffer.from([0x04, 0x00, 0x04, 0x00]), body]).toString('hex').toUpperCase());

  // Accessory reports the new controls.
  for (const hex of [
    '0400040009003001000000',   // heart rate on
    '0400040009003701000000',   // hearing protection on
    '040004000900384B000000',   // hearing protection level 75
    '0400040009002F01000000',   // HPS gain swipe on
    '0400040009001E01000000',   // auto answer on
    '0400040009002702000000',   // software mute off
    '0400040009002001000000',   // automatic connection on
    '0400040009003602000000',   // allow auto connect off
    '0400040009001C01000000',   // crown rotation front->back
    '040004000900400A000000',   // in-case tone volume 10
  ]) window.__podNative.onPacket(hex);

  click('[data-act="tab"][data-tab="device"]');
  assert.equal(document.querySelector('[data-input="toggle"][data-key="48"]').checked, true, 'heart rate switch');
  assert.equal(document.querySelector('[data-input="toggle"][data-key="55"]').checked, true, 'hearing protection switch');
  assert.ok(document.body.textContent.includes('听力保护'));
  assert.ok(document.body.textContent.includes('头部手势'));

  change('[data-input="toggle"][data-key="48"]', (el) => { el.checked = false; });
  assert.ok(sent.includes('0400040009003002000000'), 'heart rate off frame');

  change('[data-input="hearingProtectionLevel"]', (el) => { el.value = '40'; });
  assert.ok(sent.includes('0400040009003828000000'), 'hearing protection level 40 frame');

  click('[data-act="tab"][data-tab="settings"]');
  assert.ok(document.body.textContent.includes('连接与通话'));
  assert.equal(document.querySelector('[data-input="toggle"][data-key="30"]').checked, true, 'auto answer switch');
  assert.equal(document.querySelector('[data-input="toggle"][data-key="39"]').checked, false, 'software mute switch');
  change('[data-input="toggle"][data-key="30"]', (el) => { el.checked = false; });
  assert.ok(sent.includes('0400040009001E02000000'), 'auto answer off frame');

  assert.ok(document.body.textContent.includes('数码旋钮方向'));
  assert.ok(document.querySelector('[data-act="choose"][data-id="28"][data-val="1"]').classList.contains('on'));
  click('[data-act="choose"][data-id="28"][data-val="2"]');
  assert.ok(sent.includes('0400040009001C02000000'), 'crown rotation back->front');

  change('[data-input="inCaseToneVolume"]', (el) => { el.value = '30'; });
  assert.ok(sent.includes('040004000900401E000000'), 'in-case tone volume 30');
});

await check('head gestures: nod answers, shake declines', async () => {
  const headTrackingPacket = (h, v) => {
    const payload = Buffer.alloc(49);
    payload.writeInt16LE(h, 45);
    payload.writeInt16LE(v, 47);
    return Buffer.concat([Buffer.from([0x04, 0x00, 0x04, 0x00, 0x17, 0x00]), payload]).toString('hex').toUpperCase();
  };
  const START = '04000400170000001000100008A102420B080E10021A0501409C0000';
  const STOP = '040004001700000010001100087E1002420B084E10021A050100000000';

  click('[data-act="tab"][data-tab="device"]');
  const before = sent.filter((x) => x === START).length;
  window.__podNative.onCallState(1);
  assert.equal(sent.filter((x) => x === START).length, before + 1, 'head tracking started on ringing');
  assert.ok(document.body.textContent.includes('检测中'));

  // Three alternating vertical extremes → nod → answer.
  for (const v of [0, 800, -800, 800, -800]) window.__podNative.onPacket(headTrackingPacket(0, v));
  assert.deepEqual(calls.callActions, ['answer']);
  assert.ok(sent.includes(STOP), 'head tracking stopped after the gesture');
  assert.ok(document.body.textContent.includes('已通过点头接听来电'));

  window.__podNative.onCallState(0);
  window.__podNative.onCallState(1);
  assert.equal(sent.filter((x) => x === START).length, before + 2, 'second call starts tracking again');
  // Horizontal oscillation → shake → decline.
  for (const h of [0, 900, -900, 900, -900]) window.__podNative.onPacket(headTrackingPacket(h, 0));
  assert.deepEqual(calls.callActions, ['answer', 'decline']);
  window.__podNative.onCallState(0);

  // Turning the feature off: no tracking started on the next call.
  click('[data-act="tab"][data-tab="device"]');
  change('[data-input="set"][data-key="headGestures"]', (el) => { el.checked = false; });
  assert.equal(prefs.get('set.headGestures'), '0');
  window.__podNative.onCallState(1);
  assert.equal(sent.filter((x) => x === START).length, before + 2, 'no tracking when disabled');
  window.__podNative.onCallState(0);
});

await check('magic keys are persisted; proximity popup only for our verified address', () => {
  window.__podNative.onPacket('0400040031000201000200AABB04000200CCDD');
  assert.equal(prefs.get('keys.irk'), 'AABB');
  assert.equal(prefs.get('keys.enc'), 'CCDD');

  // Real IRK/ENC_KEY frame → stored both as legacy keys and in the per-device profile.
  const irk = Buffer.from('00112233445566778899AABBCCDDEEFF', 'hex');
  const encKey = Buffer.from('11111111111111111111111111111111', 'hex');
  const keysFrame = Buffer.concat([
    Buffer.from([0x04, 0x00, 0x04, 0x00, 0x31, 0x00, 0x02]),
    Buffer.from([0x01, 0x00, 0x10, 0x00]), irk,
    Buffer.from([0x04, 0x00, 0x10, 0x00]), encKey,
  ]).toString('hex').toUpperCase();
  window.__podNative.onPacket(keysFrame);
  assert.equal(prefs.get('keys.irk'), irk.toString('hex').toUpperCase());
  prefs.set('device.name', 'AirPods Pro');

  // Bluetooth ah(): reverse key, reverse zero-padded prand, AES-128-ECB, reverse, first 3 bytes.
  const ah = (key, prandLe) => {
    const rk = Buffer.from(key).reverse();
    const block = Buffer.alloc(16);
    Buffer.from(prandLe).copy(block, 0);
    const input = Buffer.from(block).reverse();
    const cipher = crypto.createCipheriv('aes-128-ecb', rk, null);
    cipher.setAutoPadding(false);
    const out = Buffer.concat([cipher.update(input), cipher.final()]);
    return Buffer.from(out).reverse().subarray(0, 3);
  };
  const prandLe = [0x35, 0x12, 0x7A];
  const hashLe = ah(irk, prandLe);
  const rpa = Buffer.from([prandLe[2], prandLe[1], prandLe[0], hashLe[2], hashLe[1], hashLe[0]]);
  const rpaText = Array.from(rpa).map((b) => b.toString(16).padStart(2, '0')).join(':').toUpperCase();

  // Advertisement: lid byte 0x07 has bit 3 clear → open; encrypted block carries
  // left 78% charging / right 64% / case 41%.
  const plain = Buffer.alloc(16);
  plain[1] = 0x80 | 78;
  plain[2] = 64;
  plain[3] = 41;
  const ec = crypto.createCipheriv('aes-128-ecb', encKey, null);
  ec.setAutoPadding(false);
  const encBlock = Buffer.concat([ec.update(plain), ec.final()]);
  const ad = Buffer.concat([Buffer.from([0x07, 0x19, 1, 0x24, 0x20, 0x20, 0x00, 0x00, 0x07, 0x00, 0x05]), encBlock]);

  // Drop the legacy keys: the popup must still work through the device profile.
  prefs.delete('keys.irk');
  prefs.delete('keys.enc');
  window.__podNative.onProximity(ad.toString('hex').toUpperCase(), rpaText);
  assert.equal(calls.popup.length, 1, 'popup shown once via the stored profile');
  assert.equal(calls.popup[0].name, 'Pods');
  assert.equal(calls.popup[0].ad.left.level, 78);
  assert.equal(calls.popup[0].ad.left.charging, true);
  assert.equal(calls.popup[0].ad.case.level, 41);
  assert.equal(calls.popup[0].ad.precise, true);

  // Repeated advert with the lid still open does not pop again.
  window.__podNative.onProximity(ad.toString('hex').toUpperCase(), rpaText);
  assert.equal(calls.popup.length, 1);

  // Somebody else's address: coarse data only, never a popup.
  window.__podNative.onProximity(ad.toString('hex').toUpperCase(), 'AA:BB:CC:DD:EE:FF');
  assert.equal(calls.popup.length, 1);
});

await check('low battery alert, history and find-earbuds signal', () => {
  click('[data-act="tab"][data-tab="device"]');
  // Left bud drops to 15% while discharging → one alert.
  window.__podNative.onPacket('0400040004000104010F0201');
  assert.equal(calls.alerts.length, 1, 'low battery alert');
  assert.ok(calls.alerts[0][1].includes('左耳电量 15%'), JSON.stringify(calls.alerts));
  // Another low sample does not alert again until it recovers.
  window.__podNative.onPacket('0400040004000104010E0201');
  assert.equal(calls.alerts.length, 1);
  window.__podNative.onPacket('040004000400010401320201');
  window.__podNative.onPacket('040004000400010401330201');
  assert.ok(document.body.textContent.includes('电量历史'));

  const before = calls.scanStarts;
  click('[data-act="findStart"]');
  assert.equal(calls.scanStarts, before + 1, 'find starts the BLE scan');
  window.__podNative.onProximity('00', 'AA:BB:CC:DD:EE:FF', '-50');
  assert.ok(document.body.textContent.includes('非常近'), 'signal level rendered');
  assert.equal(document.querySelectorAll('.bars span.on').length, 5);
  click('[data-act="findStop"]');
  assert.ok(document.body.textContent.includes('信号探测'));
});

await check('device info sheet lists all Information fields', () => {
  click('[data-act="tab"][data-tab="device"]');
  assert.ok(document.body.textContent.includes('设备信息'));
  assert.ok(document.body.textContent.includes('A3048'));
  assert.ok(document.body.textContent.includes('Apple Inc.'));
  assert.ok(document.body.textContent.includes('TESTSERIAL01'));
});

await check('packet log, notification text and disconnect', () => {
  click('[data-act="tab"][data-tab="settings"]');
  click('[data-act="log"]');
  assert.ok(document.body.textContent.includes('→ 04000400'), 'log lines rendered');
  assert.ok(calls.notify.length > 0);
  const lastNotify = calls.notify[calls.notify.length - 1][1];
  assert.ok(lastNotify.includes('L 51%') && lastNotify.includes('R 100%') && lastNotify.includes('盒 17%'), lastNotify);

  click('[data-act="tab"][data-tab="connect"]');
  click('[data-act="disconnect"]');
  assert.equal(calls.disconnect, 1);
  window.__podNative.onClosed('');
  assert.ok(document.body.textContent.includes('未连接'));
});

await check('foreground keep-alive, notification actions and auto-reconnect', async () => {
  click('[data-act="tab"][data-tab="connect"]');
  click('[data-act="connect"]');
  window.__podNative.onOpen();
  await tick(20);
  assert.equal(calls.keepAlive[calls.keepAlive.length - 1], true, 'keepAlive(true) on open');

  // Notification action: cycle listening mode (transparency → adaptive).
  window.__podNative.onPacket('0400040009000D03000000');
  window.__podNative.onNotificationAction('cycle');
  assert.ok(sent.includes('0400040009000D04000000'), 'notification cycle switches mode');

  // Link drop (not user initiated) → auto-reconnect scheduled, service kept alive.
  window.__podNative.onClosed('链路中断');
  click('[data-act="tab"][data-tab="device"]');
  assert.ok(document.body.textContent.includes('自动重连'), document.body.textContent.slice(0, 200));
  const aliveAfterDrop = calls.keepAlive[calls.keepAlive.length - 1];
  assert.equal(aliveAfterDrop, true, 'service stays alive while reconnecting');

  // User disconnect cancels the retry loop and stops the service.
  window.__podNative.onNotificationAction('disconnect');
  assert.equal(calls.keepAlive[calls.keepAlive.length - 1], false, 'keepAlive(false) on user disconnect');
  assert.ok(calls.disconnect >= 1);
  assert.ok(document.body.textContent.includes('未连接'));

  // An initial connect failure shows the error and does NOT start a retry loop.
  click('[data-act="tab"][data-tab="connect"]');
  click('[data-act="connect"]');
  window.__podNative.onClosed('连接超时（设备 8 秒无响应）');
  click('[data-act="tab"][data-tab="device"]');
  assert.ok(document.body.textContent.includes('连接超时'), 'failure reason shown');
  assert.ok(!document.body.textContent.includes('自动重连（第'), 'no reconnect after initial failure');
  assert.ok(!document.body.textContent.includes('正在重连'));
});

dom.window.close();
console.log(`\n${passed} passed`);
process.exit(0);
