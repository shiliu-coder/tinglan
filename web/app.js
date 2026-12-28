/* PodBridge web UI: talks to the Rust core (core.wasm) and the Java shell
 * (window.PodAndroid). All protocol logic lives in WASM; this file is only
 * glue, state and rendering. */
(function () {
  'use strict';

  // ---------------------------------------------------------------- helpers

  const ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  function esc(v) {
    return String(v == null ? '' : v).replace(/[&<>"']/g, (c) => ESC[c]);
  }
  function parseJson(text) {
    if (!text) return null;
    try { return JSON.parse(text); } catch (e) { return null; }
  }

  // ------------------------------------------------------------- native bridge

  const N = window.PodAndroid || null;
  function ncall(name, ...args) {
    if (!N || typeof N[name] !== 'function') return null;
    try { return N[name](...args); } catch (e) { console.warn('native.' + name, e); return null; }
  }
  function pref(key, fallback) {
    const v = ncall('getPref', key);
    return v == null ? fallback : v;
  }
  function setPref(key, value) {
    ncall('setPref', key, String(value));
  }
  function setting(key, fallback) {
    const v = pref(PREFS[key], null);
    if (v == null) return fallback;
    return v === '1' || v === 'true';
  }
  function setSetting(key, on) {
    setPref(PREFS[key], on ? '1' : '0');
  }

  const PREFS = {
    addr: 'device.address',
    name: 'device.name',
    irk: 'keys.irk',
    enc: 'keys.enc',
    earAuto: 'set.earAuto',
    stemKeys: 'set.stemKeys',
    autoConnect: 'set.autoConnect',
    popup: 'set.popup',
    claim: 'set.claimOwnership',
    headGestures: 'set.headGestures',
    lowBattery: 'set.lowBattery',
    autoReconnect: 'set.autoReconnect',
  };

  const PROFILES_KEY = 'devices';
  const HISTORY_KEY = 'podbridge.batteryHistory';

  // -------------------------------------------------------------------- wasm

  let W = null;
  const enc = new TextEncoder();
  const dec = new TextDecoder();

  async function loadWasm() {
    const resp = await fetch('core.wasm');
    const bytes = await resp.arrayBuffer();
    const started = await WebAssembly.instantiate(bytes, {
      env: { pod_host_now_ms: () => Date.now() },
    });
    W = started.instance.exports;
  }

  function allocBuf(bytes) {
    if (!bytes || bytes.length === 0) return { ptr: 0, len: 0 };
    const ptr = W.pod_alloc(bytes.length);
    new Uint8Array(W.memory.buffer, ptr, bytes.length).set(bytes);
    return { ptr, len: bytes.length };
  }

  function out(fn) {
    const lenPtr = W.pod_alloc(4);
    try {
      const ptr = fn(lenPtr);
      const len = new DataView(W.memory.buffer).getUint32(lenPtr, true);
      if (!ptr || len === 0) {
        if (ptr) W.pod_free(ptr, len);
        return null;
      }
      const copy = new Uint8Array(W.memory.buffer, ptr, len).slice();
      W.pod_free(ptr, len);
      return copy;
    } finally {
      W.pod_free(lenPtr, 4);
    }
  }

  function outText(fn) {
    const bytes = out(fn);
    return bytes ? dec.decode(bytes) : null;
  }

  function outJson(fn) {
    const text = outText(fn);
    if (!text) return null;
    return parseJson(text);
  }

  function withInput(bytes, fn) {
    const buf = allocBuf(bytes);
    try {
      return out((lenPtr) => fn(buf.ptr, buf.len, lenPtr));
    } finally {
      if (buf.ptr) W.pod_free(buf.ptr, buf.len);
    }
  }

  function toHex(bytes) {
    let s = '';
    for (let i = 0; i < bytes.length; i++) s += bytes[i].toString(16).padStart(2, '0');
    return s.toUpperCase();
  }

  function fromHex(hex) {
    if (!hex) return new Uint8Array(0);
    const clean = String(hex).replace(/[^0-9a-fA-F]/g, '');
    if (clean.length % 2 !== 0) return new Uint8Array(0);
    const bytes = new Uint8Array(clean.length / 2);
    for (let i = 0; i < bytes.length; i++) bytes[i] = parseInt(clean.substr(i * 2, 2), 16);
    return bytes;
  }

  function macBytes(addr) {
    const parts = String(addr || '').split(':');
    if (parts.length !== 6) return null;
    const out = new Uint8Array(6);
    for (let i = 0; i < 6; i++) {
      const v = parseInt(parts[i], 16);
      if (isNaN(v)) return null;
      out[i] = v;
    }
    return out;
  }

  const api = {
    create() { if (W) W.pod_create(); },
    setClaim(on) { if (W) W.pod_set_claim_ownership(on ? 1 : 0); },
    startupSteps() {
      const bytes = W ? out((lenPtr) => W.pod_startup_steps(lenPtr)) : null;
      if (!bytes) return [];
      const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
      const steps = [];
      let i = 0;
      while (i + 8 <= bytes.length) {
        const delay = view.getUint32(i, true);
        const len = view.getUint32(i + 4, true);
        i += 8;
        if (i + len > bytes.length) break;
        steps.push({ delay: delay, frame: toHex(bytes.subarray(i, i + len)) });
        i += len;
      }
      return steps;
    },
    ingest(hex) {
      const bytes = fromHex(hex);
      if (!bytes.length) return [];
      const text = withInput(bytes, (p, l, lp) => W.pod_ingest(p, l, lp));
      if (!text) return [];
      return parseJson(dec.decode(text)) || [];
    },
    applyControl(id, values) {
      const v = [0, 0, 0, 0];
      (values || []).forEach((x, i) => { if (i < 4) v[i] = x & 0xFF; });
      const bytes = out((lp) => W.pod_apply_control(id & 0xFF, v[0], v[1], v[2], v[3], lp));
      return bytes ? toHex(bytes) : null;
    },
    request(ordinal) {
      const bytes = out((lp) => W.pod_request(ordinal, lp));
      return bytes ? toHex(bytes) : null;
    },
    rename(name) {
      const bytes = withInput(enc.encode(name), (p, l, lp) => W.pod_rename(p, l, lp));
      return bytes ? toHex(bytes) : null;
    },
    setEq(enabled, low, mid, high) {
      const bytes = out((lp) => W.pod_set_eq(enabled ? 1 : 0, low, mid, high, lp));
      return bytes ? toHex(bytes) : null;
    },
    setTone(phone, media, gains) {
      const bytes = new Uint8Array(32);
      const view = new DataView(bytes.buffer);
      for (let i = 0; i < 8; i++) view.setFloat32(i * 4, gains[i] || 0, true);
      const result = withInput(bytes, (p, l, lp) => W.pod_set_tone(phone ? 1 : 0, media ? 1 : 0, p, l, lp));
      return result ? toHex(result) : null;
    },
    disconnected() { if (W) W.pod_disconnected(); },
    state() { return outJson((lp) => W.pod_state(lp)) || {}; },
    keys() { return outJson((lp) => W.pod_keys(lp)) || {}; },
    packetLog(max) { return outJson((lp) => W.pod_packet_log(max, lp)) || []; },
    proximity(adv, key, irk, rpa) {
      if (!W) return { ok: false, error: 'core not loaded' };
      const a = allocBuf(adv), k = allocBuf(key), i = allocBuf(irk), r = allocBuf(rpa);
      try {
        const text = outText((lp) => W.pod_proximity(a.ptr, a.len, k.ptr, k.len, i.ptr, i.len, r.ptr, r.len, lp));
        return parseJson(text) || { ok: false, error: 'malformed result' };
      } catch (e) {
        return { ok: false, error: String(e) };
      } finally {
        if (a.ptr) W.pod_free(a.ptr, a.len);
        if (k.ptr) W.pod_free(k.ptr, k.len);
        if (i.ptr) W.pod_free(i.ptr, i.len);
        if (r.ptr) W.pod_free(r.ptr, r.len);
      }
    },
  };

  // -------------------------------------------------------------- constants

  const MODE_BYTE = { off: 1, anc: 2, transparency: 3, adaptive: 4 };
  const MODE_LABEL = { off: '关闭', anc: '降噪', transparency: '通透', adaptive: '自适应' };
  const EAR_LABEL = { bothIn: '双耳入耳', oneIn: '单耳入耳', noneIn: '未入耳' };

  const BUTTON_LABELS = ['播放/暂停', '下一首', '上一首', '降噪切换', 'Siri', '关闭'];
  const BUTTON_KEYS = ['playPause', 'next', 'previous', 'noiseControl', 'assistant', 'off'];
  const BUTTON_VALUES = [2, 3, 4, 5, 1, 0x7F];
  const HOLD_LABELS = ['降噪切换', 'Siri'];
  const HOLD_KEYS = ['noiseControl', 'assistant'];
  const HOLD_VALUES = [1, 5];
  const MIC_LABELS = ['自动', '右耳', '左耳'];
  const MIC_KEYS = ['auto', 'right', 'left'];
  const MIC_VALUES = [0, 1, 2];
  const PRESS_SPEED_LABELS = ['默认', '更慢', '最慢'];
  const PRESS_SPEED_KEYS = ['default', 'slower', 'slowest'];
  const SWIPE_SPEED_LABELS = ['默认', '更长', '最长'];
  const SWIPE_SPEED_KEYS = ['default', 'longer', 'longest'];

  const CID = {
    MIC_MODE: 0x01,
    EAR_DETECTION: 0x0A,
    LISTENING_MODE: 0x0D,
    CROWN_ROTATION: 0x1C,
    AUTO_ANSWER: 0x1E,
    AUTOMATIC_CONNECTION: 0x20,
    SOFTWARE_MUTE: 0x27,
    HPS_GAIN_SWIPE: 0x2F,
    HRM_STATE: 0x30,
    SIRI_MULTITONE: 0x32,
    ALLOW_AUTO_CONNECT: 0x36,
    HEARING_PROTECTION: 0x37,
    HEARING_PROTECTION_LEVEL: 0x38,
    IN_CASE_TONE_VOLUME: 0x40,
    VOICE_TRIGGER: 0x12,
    SINGLE_CLICK: 0x14,
    DOUBLE_CLICK: 0x15,
    CLICK_HOLD: 0x16,
    DOUBLE_CLICK_INTERVAL: 0x17,
    CLICK_HOLD_INTERVAL: 0x18,
    ONE_BUD_ANC: 0x1B,
    VOLUME_SWIPE_INTERVAL: 0x23,
    VOLUME_SWIPE: 0x25,
    ADAPTIVE_VOLUME: 0x26,
    CONVERSATION_AWARENESS: 0x28,
    HEARING_AID: 0x2C,
    AUTO_ANC_STRENGTH: 0x2E,
    IN_CASE_TONE: 0x31,
    HEARING_ASSIST: 0x33,
    ALLOW_OFF: 0x34,
    SLEEP_DETECTION: 0x35,
    CHIME_VOLUME: 0x1F,
    DYNAMIC_END_OF_CHARGE: 0x3B,
  };

  // ------------------------------------------------------------------ state

  const S = {
    tab: 'device',
    connected: false,
    connecting: false,
    error: '',
    state: {},
    platform: {},
    devices: [],
    appVersion: '',
    showLog: false,
    log: [],
    renameOpen: false,
    lidOpen: false,
    lastPopupAt: 0,
    address: null,
    finding: false,
    scanRssi: null,
    batteryAlerted: false,
    userDisconnected: false,
    reconnectAttempt: 0,
    showAllDevices: false,
  };

  let reconnectTimer = 0;
  let connectTimer = 0;

  function clearReconnect() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = 0;
    }
  }

  function scheduleReconnect() {
    const addr = S.address || pref(PREFS.addr, null);
    if (!addr) return;
    clearReconnect();
    const delay = Math.min(15000, 2000 + S.reconnectAttempt * 2000);
    S.reconnectAttempt++;
    S.error = `连接已断开，${Math.round(delay / 1000)} 秒后自动重连（第 ${S.reconnectAttempt} 次）…`;
    ncall('notifyState', 'PodBridge', S.error);
    render();
    reconnectTimer = setTimeout(() => {
      reconnectTimer = 0;
      if (S.connected || S.connecting || S.userDisconnected) return;
      connect(addr);
    }, delay);
  }

  // ---- per-device profiles (several pairs can be remembered) --------------
  function loadProfiles() {
    const parsed = parseJson(pref(PROFILES_KEY, '{}'));
    return parsed && typeof parsed === 'object' ? parsed : {};
  }

  function rememberProfile(address, patch) {
    if (!address) return;
    const all = loadProfiles();
    all[address] = Object.assign({}, all[address] || {}, patch);
    setPref(PROFILES_KEY, JSON.stringify(all));
  }

  // ---- battery history (rolled locally, last 7 days, 500 samples) ---------
  function loadHistory() {
    try {
      const parsed = JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch (e) {
      return [];
    }
  }

  function saveHistory(list) {
    try {
      localStorage.setItem(HISTORY_KEY, JSON.stringify(list));
    } catch (e) {
      // storage unavailable or full: history is a convenience, not critical
    }
  }

  function recordBattery(st) {
    const b = st.battery || {};
    const entry = { t: Date.now() };
    if (b.single) entry.s = b.single.level;
    if (b.left) entry.l = b.left.level;
    if (b.right) entry.r = b.right.level;
    if (b.case) entry.c = b.case.level;
    const keys = Object.keys(entry).filter((k) => k !== 't');
    if (!keys.length) return;
    const list = loadHistory();
    const last = list[list.length - 1];
    const now = Date.now();
    if (last && keys.every((k) => last[k] === entry[k]) && now - last.t < 60000) return;
    list.push(entry);
    while (list.length && (list.length > 500 || now - list[0].t > 7 * 24 * 3600 * 1000)) list.shift();
    saveHistory(list);
  }

  function headlineOf(entry) {
    if (typeof entry.l === 'number' && typeof entry.r === 'number') return Math.min(entry.l, entry.r);
    if (typeof entry.l === 'number') return entry.l;
    if (typeof entry.r === 'number') return entry.r;
    if (typeof entry.s === 'number') return entry.s;
    return null;
  }

  function sparklineSvg(list, hours) {
    const cutoff = Date.now() - hours * 3600 * 1000;
    const points = list
      .filter((e) => e.t >= cutoff)
      .map((e) => ({ t: e.t, v: headlineOf(e) }))
      .filter((p) => typeof p.v === 'number');
    if (points.length < 2) return '';
    const w = 100;
    const h = 28;
    const span = Math.max(1, points[points.length - 1].t - points[0].t);
    const pts = points
      .map((p) => `${(((p.t - points[0].t) / span) * w).toFixed(1)},${(h - 2 - (p.v / 100) * (h - 4)).toFixed(1)}`)
      .join(' ');
    return `<svg class="spark" viewBox="0 0 ${w} ${h}" preserveAspectRatio="none"><polyline points="${pts}"/></svg>`;
  }

  function checkLowBattery(st) {
    const threshold = parseInt(pref(PREFS.lowBattery, '20'), 10);
    if (!(threshold > 0)) {
      S.batteryAlerted = false;
      return;
    }
    const b = st.battery || {};
    const leftLow = !!(b.left && !b.left.charging && b.left.level <= threshold);
    const rightLow = !!(b.right && !b.right.charging && b.right.level <= threshold);
    const buds = [b.left, b.right].filter(Boolean);
    if ((leftLow || rightLow) && !S.batteryAlerted) {
      S.batteryAlerted = true;
      const bud = leftLow ? b.left : b.right;
      const text = `${leftLow ? '左耳' : '右耳'}电量 ${bud.level}%，请注意充电`;
      ncall('alert', st.name || 'AirPods', text);
      toast(text);
    } else if (!leftLow && !rightLow && S.batteryAlerted && buds.every((x) => x.level > threshold + 5 || x.charging)) {
      S.batteryAlerted = false;
    }
  }

  function signalInfo() {
    const sr = S.scanRssi;
    if (!sr) return { bars: 0, label: '搜索中…' };
    if (Date.now() - sr.at > 10000) return { bars: 0, label: '未检测到信号' };
    const r = sr.rssi;
    const bars = r >= -55 ? 5 : r >= -65 ? 4 : r >= -75 ? 3 : r >= -85 ? 2 : 1;
    const label = bars === 5 ? '非常近' : bars === 4 ? '很近' : bars === 3 ? '较近' : bars === 2 ? '有点远' : '很远';
    return { bars: bars, label: `${label}（${r} dBm）` };
  }

  // Head gestures: nod (vertical motion) answers a call, shake (horizontal) declines.
  const gesture = {
    active: false,
    callState: 'idle',
    status: '',
    vertical: null,
    horizontal: null,
    deadline: 0,
  };

  function newAxis() {
    return { last: 0, hasLast: false, direction: 0, peak: 0, extremes: [] };
  }

  /** Feeds one acceleration sample into an axis; true when 3 alternating extremes occurred. */
  function feedAxis(axis, value) {
    if (typeof value !== 'number' || !isFinite(value) || Math.abs(value) > 6000) return false;
    if (!axis.hasLast) {
      axis.last = value;
      axis.peak = value;
      axis.hasLast = true;
      return false;
    }
    const delta = value - axis.last;
    axis.last = value;
    if (Math.abs(delta) < 60) return false;
    const dir = delta > 0 ? 1 : -1;
    if (axis.direction === 0) {
      axis.direction = dir;
      axis.peak = value;
      return false;
    }
    if (dir === axis.direction) {
      if ((dir > 0 && value > axis.peak) || (dir < 0 && value < axis.peak)) axis.peak = value;
      return false;
    }
    const peaked = axis.peak;
    axis.direction = dir;
    axis.peak = value;
    if (Math.abs(peaked) < 400) return false;
    const sign = peaked > 0 ? 1 : -1;
    const list = axis.extremes;
    if (list.length === 0 || list[list.length - 1].sign !== sign) {
      list.push({ sign: sign, amp: Math.abs(peaked), at: Date.now() });
    }
    while (list.length && Date.now() - list[0].at > 2500) list.shift();
    if (list.length > 8) list.shift();
    if (list.length < 3) return false;
    const recent = list.slice(-3);
    return recent[0].sign !== recent[1].sign && recent[1].sign !== recent[2].sign;
  }

  function axisAmplitude(axis) {
    if (!axis || !axis.extremes.length) return 0;
    const recent = axis.extremes.slice(-3);
    return recent.reduce((sum, e) => sum + e.amp, 0) / recent.length;
  }

  function startGestureSession() {
    if (gesture.active || !S.connected) return;
    gesture.active = true;
    gesture.vertical = newAxis();
    gesture.horizontal = newAxis();
    gesture.deadline = Date.now() + 12000;
    gesture.status = '检测中：点头接听 / 摇头挂断';
    sendFrame(api.request(5)); // head tracking start
    render();
  }

  function stopGestureSession() {
    if (!gesture.active) return;
    gesture.active = false;
    gesture.vertical = null;
    gesture.horizontal = null;
    sendFrame(api.request(6)); // head tracking stop
  }

  function feedGesture(ev) {
    if (!gesture.active) return;
    if (Date.now() > gesture.deadline) {
      stopGestureSession();
      gesture.status = '未检测到手势';
      render();
      setTimeout(() => { if (!gesture.active) { gesture.status = ''; render(); } }, 2500);
      return;
    }
    const nod = feedAxis(gesture.vertical, ev.vertical);
    const shake = feedAxis(gesture.horizontal, ev.horizontal);
    if (nod && axisAmplitude(gesture.vertical) >= axisAmplitude(gesture.horizontal) * 0.8) {
      finishGesture(true);
    } else if (shake && axisAmplitude(gesture.horizontal) >= axisAmplitude(gesture.vertical) * 0.8) {
      finishGesture(false);
    }
  }

  function finishGesture(accept) {
    if (!gesture.active) return;
    gesture.active = false;
    gesture.vertical = null;
    gesture.horizontal = null;
    sendFrame(api.request(6));
    const ok = ncall('callAction', accept ? 'answer' : 'decline');
    gesture.status = accept
      ? (ok ? '已通过点头接听来电' : '点头手势已识别（缺少通话权限）')
      : (ok ? '已通过摇头挂断来电' : '摇头手势已识别（缺少通话权限）');
    toast(gesture.status);
    render();
    setTimeout(() => { if (!gesture.active) { gesture.status = ''; render(); } }, 3000);
  }

  let sessionToken = 0;
  let pollTimer = 0;
  let toastTimer = 0;

  function toast(text) {
    const el = document.getElementById('toast');
    if (!el) return;
    el.textContent = text;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { el.hidden = true; }, 2200);
  }

  // ---------------------------------------------------------------- session

  function sendFrame(hex) {
    if (hex) ncall('send', hex);
  }

  function startSession() {
    const token = ++sessionToken;
    const steps = api.startupSteps();
    let at = 0;
    for (const step of steps) {
      at += step.delay;
      setTimeout(() => { if (token === sessionToken) sendFrame(step.frame); }, at);
    }
    setTimeout(() => {
      if (token !== sessionToken) return;
      sendFrame(api.request(0));   // battery
      sendFrame(api.request(1));   // ear detection
      sendFrame(api.request(10));  // capabilities
    }, at + 250);
    clearInterval(pollTimer);
    pollTimer = setInterval(() => {
      if (!S.connected) return;
      sendFrame(api.request(0));
      sendFrame(api.request(1));
    }, 30000);
    if (setting('popup', true)) ncall('startScan');
  }

  function stopTimers() {
    sessionToken++;
    clearInterval(pollTimer);
    pollTimer = 0;
  }

  function connect(address) {
    if (!address || S.connecting) return;
    clearReconnect();
    clearTimeout(connectTimer);
    S.connecting = true;
    S.connected = false;
    S.error = '';
    S.userDisconnected = false;
    S.address = address;
    S.batteryAlerted = false;
    setPref(PREFS.addr, address);
    render();
    ncall('connect', address);
    // Safety net in case the native side never calls back.
    connectTimer = setTimeout(() => {
      if (!S.connecting) return;
      ncall('disconnect');
      S.connecting = false;
      S.connected = false;
      S.error = '连接超时（15 秒无响应）';
      ncall('keepAlive', false);
      render();
    }, 15000);
  }

  function disconnect() {
    stopTimers();
    clearReconnect();
    clearTimeout(connectTimer);
    connectTimer = 0;
    S.userDisconnected = true;
    S.reconnectAttempt = 0;
    gesture.active = false;
    gesture.callState = 'idle';
    gesture.status = '';
    S.finding = false;
    S.scanRssi = null;
    ncall('disconnect');
    ncall('keepAlive', false);
    S.connected = false;
    S.connecting = false;
    S.error = '';
    if (W) api.disconnected();
    syncState();
  }

  function syncState() {
    if (!W) return;
    const st = api.state();
    S.state = st || {};
    if (S.state.name) {
      setPref(PREFS.name, S.state.name);
      const addr = S.address || pref(PREFS.addr, null);
      const known = addr ? loadProfiles()[addr] : null;
      if (addr && (!known || known.name !== S.state.name)) rememberProfile(addr, { name: S.state.name });
    }
    if (S.connected) {
      recordBattery(S.state);
      checkLowBattery(S.state);
    }
    updateNotification();
    render();
  }

  function updateNotification() {
    if (!S.connected) {
      ncall('clearNotification');
      return;
    }
    const st = S.state || {};
    const b = st.battery || {};
    const parts = [];
    if (b.single) parts.push(b.single.level + '%');
    else {
      if (b.left) parts.push('L ' + b.left.level + '%');
      if (b.right) parts.push('R ' + b.right.level + '%');
      if (b.case) parts.push('盒 ' + b.case.level + '%');
    }
    const mode = MODE_LABEL[st.listeningMode] || '';
    ncall('notifyState', st.name || 'AirPods', parts.join(' ') + (mode ? ' · ' + mode : ''));
  }

  function persistKeys() {
    const keys = api.keys();
    const addr = S.address || pref(PREFS.addr, null);
    const patch = {};
    if (keys.irk) {
      setPref(PREFS.irk, keys.irk);
      patch.irk = keys.irk;
    }
    if (keys.encKey) {
      setPref(PREFS.enc, keys.encKey);
      patch.enc = keys.encKey;
    }
    if (addr && Object.keys(patch).length) rememberProfile(addr, patch);
  }

  function handleEvent(ev) {
    switch (ev.type) {
      case 'earDetection':
        if (ev.action && setting('earAuto', true)) {
          ncall('media', ev.action === 'play' ? 'play' : 'pause');
        }
        break;
      case 'stemPress':
        if (setting('stemKeys', true)) {
          if (ev.press === 'single') ncall('media', 'playPause');
          else if (ev.press === 'double') ncall('media', 'next');
          else if (ev.press === 'triple') ncall('media', 'previous');
          else if (ev.press === 'long') cycleMode();
        }
        break;
      case 'conversationAwareness':
        if (ev.speaking === true) ncall('media', 'duck');
        else if (ev.speaking === false) ncall('media', 'restore');
        break;
      case 'magicKeys':
      case 'information':
        persistKeys();
        break;
      case 'headTracking':
        if (gesture.active) feedGesture(ev);
        break;
      case 'link':
        if (ev.kind === 'disconnect') {
          stopTimers();
          S.connected = false;
          S.error = '设备已断开';
        }
        break;
      default:
        break;
    }
  }

  function handleProximity(advHex, address) {
    const adv = fromHex(advHex);
    const rpa = macBytes(address);
    const candidates = [{ name: pref(PREFS.name, null), irk: pref(PREFS.irk, ''), enc: pref(PREFS.enc, '') }];
    const profiles = loadProfiles();
    Object.keys(profiles).forEach((addr) => {
      const p = profiles[addr] || {};
      candidates.push({ name: p.name || null, irk: p.irk || '', enc: p.enc || '' });
    });
    let matched = null;
    for (const cand of candidates) {
      const irk = fromHex(cand.irk);
      if (irk.length !== 16) continue;
      const doc = api.proximity(adv, fromHex(cand.enc), irk, rpa);
      if (doc && doc.ok && doc.addressVerified === true) {
        matched = { doc: doc, name: cand.name };
        break;
      }
    }
    if (!matched) return;
    const ad = matched.doc.ad || {};
    if (!ad.paired) return;
    const now = Date.now();
    const lid = !!ad.lidOpen;
    if (lid && !S.lidOpen && now - S.lastPopupAt > 4000) {
      S.lastPopupAt = now;
      const name = matched.name || pref(PREFS.name, null) || (ad.model && ad.model.name) || 'AirPods';
      const sub = [
        ad.model && ad.model.name,
        ad.leftInEar && ad.rightInEar ? '双耳入耳' : ((ad.leftInEar || ad.rightInEar) ? '单耳入耳' : ''),
      ].filter(Boolean).join(' · ');
      ncall('showPopup', JSON.stringify({ name: name, subtitle: sub, ad: ad }));
    }
    S.lidOpen = lid;
  }

  // --------------------------------------------------------------- commands

  function applyControl(id, values) {
    const frame = api.applyControl(id, values);
    sendFrame(frame);
    syncState();
  }

  function setMode(key) {
    const byte = MODE_BYTE[key];
    if (byte) applyControl(CID.LISTENING_MODE, [byte]);
  }

  function cycleMode() {
    const st = S.state || {};
    const order = ['off', 'anc', 'transparency', 'adaptive'];
    const mask = typeof st.listeningModeSet === 'number' ? st.listeningModeSet : 15;
    let idx = order.indexOf(st.listeningMode);
    if (idx < 0) idx = 0;
    for (let step = 1; step <= order.length; step++) {
      const cand = order[(idx + step) % order.length];
      const bit = 1 << (MODE_BYTE[cand] - 1);
      if (mask === 0 || (mask & bit) !== 0) {
        setMode(cand);
        return;
      }
    }
    setMode('off');
  }

  function refresh() {
    if (!S.connected) return;
    sendFrame(api.request(0));
    sendFrame(api.request(1));
    sendFrame(api.request(10));
    sendFrame(api.request(11));
    setTimeout(syncState, 350);
  }

  function refreshPlatform() {
    S.platform = parseJson(ncall('platformInfo')) || {};
    S.devices = parseJson(ncall('bondedDevices')) || [];
  }

  // -------------------------------------------------------------- actions

  const ACT = {
    tab(el) {
      S.tab = el.dataset.tab;
      if (S.tab === 'connect' && N) refreshPlatform();
      render();
    },
    toggleAllDevices() {
      S.showAllDevices = !S.showAllDevices;
      render();
    },
    cancelConnect() {
      disconnect();
    },
    perm() {
      ncall('requestPermissions');
    },
    connect(el) {
      connect(el.dataset.addr);
    },
    disconnect() {
      disconnect();
    },
    refresh() {
      if (N) refreshPlatform();
      if (S.connected) refresh();
      render();
    },
    mode(el) {
      setMode(el.dataset.key);
    },
    renameOpen() {
      S.renameOpen = true;
      render();
    },
    renameCancel() {
      S.renameOpen = false;
      render();
    },
    renameSave() {
      const input = document.querySelector('[data-input="rename"]');
      const name = ((input && input.value) || '').trim();
      if (name) {
        sendFrame(api.rename(name));
        setPref(PREFS.name, name);
      }
      S.renameOpen = false;
      syncState();
    },
    page(el) {
      ncall('openPage', el.dataset.what, parseInt(el.dataset.pid || '0', 10));
    },
    choose(el) {
      applyControl(parseInt(el.dataset.id, 10), [parseInt(el.dataset.val, 10)]);
    },
    hold(el) {
      const hold = (S.state && S.state.pressAndHold) || {};
      const right = hold.right === 'assistant' ? 5 : (hold.right === 'noiseControl' ? 1 : 5);
      const left = hold.left === 'assistant' ? 5 : (hold.left === 'noiseControl' ? 1 : 5);
      const pair = { right: right, left: left };
      pair[el.dataset.side] = parseInt(el.dataset.val, 10);
      applyControl(CID.CLICK_HOLD, [pair.right, pair.left]);
    },
    hearing(el) {
      const aid = (S.state && S.state.hearingAid) || {};
      const on = el.dataset.on === '1' ? 1 : 2;
      const enrolled = el.dataset.field === 'enrolled' ? on : (aid.enrolled ? 1 : 2);
      const enabled = el.dataset.field === 'enabled' ? on : (aid.enabled ? 1 : 2);
      applyControl(CID.HEARING_AID, [enrolled, enabled]);
    },
    eqApply() {
      const read = (kind, dflt) => {
        const el = document.querySelector(`[data-input="${kind}"]`);
        return el ? parseInt(el.value, 10) : dflt;
      };
      const enable = document.querySelector('[data-input="eq-enable"]');
      sendFrame(api.setEq(!!(enable && enable.checked), read('eq-low', 50), read('eq-mid', 50), read('eq-high', 50)));
      setTimeout(syncState, 200);
    },
    log() {
      S.showLog = !S.showLog;
      if (S.showLog) S.log = api.packetLog(200);
      render();
    },
    logRefresh() {
      S.log = api.packetLog(200);
      render();
    },
    findStart() {
      S.finding = true;
      S.scanRssi = null;
      ncall('startScan');
      render();
    },
    findStop() {
      S.finding = false;
      ncall('stopScan');
      if (S.connected && setting('popup', true)) ncall('startScan');
      render();
    },
  };

  function onChange(e) {
    const el = e.target;
    if (!el || !el.dataset || !el.dataset.input) return;
    const kind = el.dataset.input;
    if (kind === 'toggle') {
      applyControl(parseInt(el.dataset.key, 10), [el.checked ? 1 : 2]);
    } else if (kind === 'set') {
      setSetting(el.dataset.key, el.checked);
      if (el.dataset.key === 'popup') {
        if (el.checked) ncall('startScan');
        else ncall('stopScan');
      }
      if (el.dataset.key === 'headGestures' && !el.checked && gesture.active) {
        stopGestureSession();
        gesture.status = '';
      }
      render();
    } else if (kind === 'strength') {
      applyControl(CID.AUTO_ANC_STRENGTH, [parseInt(el.value, 10)]);
    } else if (kind === 'chime') {
      applyControl(CID.CHIME_VOLUME, [parseInt(el.value, 10)]);
    } else if (kind === 'inCaseToneVolume') {
      applyControl(CID.IN_CASE_TONE_VOLUME, [parseInt(el.value, 10)]);
    } else if (kind === 'hearingProtectionLevel') {
      applyControl(CID.HEARING_PROTECTION_LEVEL, [parseInt(el.value, 10)]);
    } else if (kind === 'lowBattery') {
      setPref(PREFS.lowBattery, el.value);
      S.batteryAlerted = false;
      render();
    } else if (kind === 'tone-phone' || kind === 'tone-media') {
      const phoneEl = document.querySelector('[data-input="tone-phone"]');
      const mediaEl = document.querySelector('[data-input="tone-media"]');
      const eq = (S.state.tone && S.state.tone.eq) || [];
      const gains = [];
      for (let i = 0; i < 8; i++) gains.push(typeof eq[i] === 'number' ? eq[i] : 0);
      sendFrame(api.setTone(!!(phoneEl && phoneEl.checked), !!(mediaEl && mediaEl.checked), gains));
      setTimeout(syncState, 200);
    }
  }

  // -------------------------------------------------------------- rendering

  function card(title, body) {
    return `<section class="card"><h2>${esc(title)}</h2>${body}</section>`;
  }

  function batteryItem(label, lv) {
    return `<div class="bat"><div class="bat-label">${esc(label)}</div>` +
      `<div class="bat-val">${lv ? esc(lv.level) + '%' : '--'}</div>` +
      `<div class="bat-hint">${lv && lv.charging ? '充电中' : ''}</div></div>`;
  }

  function switchRow(title, hint, kind, key, on) {
    return `<label class="row switch"><div class="grow"><div>${esc(title)}</div>` +
      `${hint ? `<div class="sub">${esc(hint)}</div>` : ''}</div>` +
      `<input type="checkbox" data-input="${esc(kind)}" data-key="${esc(String(key))}" ${on === true ? 'checked' : ''} ${on == null ? 'disabled' : ''}></label>`;
  }

  function sliderRow(title, kind, min, max, value) {
    const v = typeof value === 'number' ? value : min;
    return `<div class="slider"><div class="row" style="border:0;padding:0"><div class="grow">${esc(title)}</div>` +
      `<span class="val">${esc(v)}</span></div>` +
      `<input type="range" min="${min}" max="${max}" value="${esc(v)}" data-input="${esc(kind)}"></div>`;
  }

  function choiceRow(items, selectedIndex, act, attrs) {
    return `<div class="choices">${items.map((label, i) => {
      const on = i === selectedIndex;
      return `<button class="chip ${on ? 'on' : ''}" data-act="${act}" ${attrs(i)}>${esc(label)}</button>`;
    }).join('')}</div>`;
  }

  function tabBtn(tab, label) {
    return `<button class="tab ${S.tab === tab ? 'on' : ''}" data-act="tab" data-tab="${tab}">${esc(label)}</button>`;
  }

  function renderDevice() {
    const st = S.state || {};
    let html = '';

    if (!S.connected) {
      html += card('状态', `<p class="muted">${esc(S.connecting ? '正在连接…' : (S.error || '未连接'))}</p>` +
        `<p class="hint">到“连接”页选择已配对的 AirPods；首次使用需先在系统蓝牙里配对。</p>` +
        `<div class="row end"><button class="btn primary" data-act="tab" data-tab="connect">去连接页</button></div>`);
    }

    const b = st.battery || {};
    const subtitle = [
      st.modelName,
      st.firmwareVersion ? '固件 ' + st.firmwareVersion : null,
      st.serialNumber ? '序列号 ' + st.serialNumber : null,
    ].filter(Boolean).join(' · ');
    let batteryHtml;
    if (b.single) batteryHtml = batteryItem('电量', b.single);
    else if (b.left || b.right || b.case) {
      batteryHtml = batteryItem('左耳', b.left) + batteryItem('右耳', b.right) + batteryItem('充电盒', b.case);
    } else {
      batteryHtml = '<p class="muted">暂无电量数据</p>';
    }
    const ear = st.ear || {};
    const earLine = EAR_LABEL[ear.summary] ? `<div class="line">入耳状态：${esc(EAR_LABEL[ear.summary])}</div>` : '';

    html += card('设备',
      `<div class="row"><div class="grow"><div class="title">${esc(st.name || 'AirPods')}</div>` +
      `${subtitle ? `<div class="sub">${esc(subtitle)}</div>` : ''}</div>` +
      `${S.connected ? '<button class="btn" data-act="renameOpen">重命名</button>' : ''}</div>` +
      `<div class="battery">${batteryHtml}</div>${earLine}`);

    if (S.renameOpen) {
      html += `<div class="sheet"><div class="sheet-card"><h3>重命名耳机</h3>` +
        `<input class="input" data-input="rename" value="${esc(st.name || '')}" maxlength="64">` +
        `<div class="row end"><button class="btn" data-act="renameCancel">取消</button>` +
        `<button class="btn primary" data-act="renameSave">保存</button></div></div></div>`;
    }

    const caps = st.capabilities || [];
    if (caps.indexOf('listeningMode') >= 0 || st.listeningMode) {
      const mask = typeof st.listeningModeSet === 'number' ? st.listeningModeSet : 15;
      const modes = [['off', '关闭'], ['anc', '降噪'], ['transparency', '通透'], ['adaptive', '自适应']];
      const btns = modes.map(([key, label]) => {
        const byte = MODE_BYTE[key];
        const allowed = mask === 0 || (mask & (1 << (byte - 1))) !== 0;
        const sel = st.listeningMode === key;
        return `<button class="seg ${sel ? 'on' : ''}" ${allowed ? '' : 'disabled'} data-act="mode" data-key="${key}">${label}</button>`;
      }).join('');
      let body = `<div class="segs">${btns}</div>`;
      if (typeof st.adaptiveStrength === 'number') body += sliderRow('自适应强度', 'strength', 0, 100, st.adaptiveStrength);
      if (typeof st.allowOff === 'boolean') {
        body += switchRow('允许完全关闭', '长按切换时可选择“关闭”', 'toggle', CID.ALLOW_OFF, st.allowOff);
      }
      html += card('降噪模式', body);
    }

    const toggles = [
      ['对话感知', CID.CONVERSATION_AWARENESS, st.conversationAwareness, '检测到说话时自动降低音量'],
      ['入耳检测', CID.EAR_DETECTION, st.earDetection, '摘下耳机自动暂停'],
      ['个性化音量', CID.ADAPTIVE_VOLUME, st.personalizedVolume, ''],
      ['单耳降噪', CID.ONE_BUD_ANC, st.oneBudNoiseControl, ''],
      ['音量滑动', CID.VOLUME_SWIPE, st.volumeSwipe, '在耳机柄上滑动调节音量'],
      ['睡眠检测', CID.SLEEP_DETECTION, st.sleepDetection, ''],
      ['入盒提示音', CID.IN_CASE_TONE, st.inCaseTone, ''],
      ['助听增强', CID.HEARING_ASSIST, st.hearingAssist, ''],
      ['高增益滑动', CID.HPS_GAIN_SWIPE, st.hpsGainSwipe, '在耳机柄上滑动调节增益'],
      ['听力保护', CID.HEARING_PROTECTION, st.hearingProtection, '防止突发大音量（AirPods Pro 3）'],
      ['心率监测', CID.HRM_STATE, st.heartRate, '耳机内置心率传感器（AirPods Pro 3）'],
      ['Siri 多音调', CID.SIRI_MULTITONE, st.siriMultitone, 'Siri 提示音使用多音调'],
      ['动态结束充电', CID.DYNAMIC_END_OF_CHARGE, st.dynamicEndOfCharge, ''],
      ['语音唤醒', CID.VOICE_TRIGGER, st.voiceTrigger, ''],
    ].filter((t) => typeof t[2] === 'boolean');
    if (toggles.length) {
      html += card('功能开关', toggles.map(([label, id, val, hint]) => switchRow(label, hint, 'toggle', id, val)).join(''));
    }

    if (typeof st.hearingProtectionLevel === 'number') {
      html += card('听力保护', sliderRow('保护等级上限', 'hearingProtectionLevel', 0, 100, st.hearingProtectionLevel));
    }

    const fields = Array.isArray(st.infoFields) ? st.infoFields : [];
    if (fields.length > 2) {
      const labels = ['名称', '型号', '制造商', '序列号', '固件版本', '待更新固件', '硬件版本', '更新器', '左耳序列号', '右耳序列号', '版本'];
      const rows = fields
        .slice(0, labels.length)
        .map((v, i) => ({ label: labels[i], value: String(v || '') }))
        .filter((r) => r.value.length > 0)
        .map((r) => `<div class="row"><div class="grow sub" style="margin:0">${esc(r.label)}</div><span class="kv">${esc(r.value)}</span></div>`)
        .join('');
      if (rows) html += card('设备信息', rows);
    }

    const history = loadHistory();
    const spark = sparklineSvg(history, 6);
    if (spark) {
      const recent = history
        .filter((e) => e.t >= Date.now() - 6 * 3600 * 1000)
        .map(headlineOf)
        .filter((v) => typeof v === 'number');
      if (recent.length >= 2) {
        const low = Math.min.apply(null, recent);
        const high = Math.max.apply(null, recent);
        html += card('电量历史（近 6 小时）',
          `<div class="spark-wrap">${spark}</div><div class="sub">最低 ${low}% · 最高 ${high}% · 采样 ${recent.length} 次</div>`);
      }
    }

    const sig = signalInfo();
    html += card('查找耳机',
      S.finding
        ? `<div class="row"><div class="grow"><div>信号强度</div><div class="sub">${esc(sig.label)}</div></div>` +
          `<div class="bars">${[1, 2, 3, 4, 5].map((i) => `<span class="${i <= sig.bars ? 'on' : ''}"></span>`).join('')}</div>` +
          `<button class="btn" data-act="findStop">停止</button></div>`
        : `<div class="row"><div class="grow"><div>信号探测</div><div class="sub">用 BLE 信号强弱判断耳机远近（开盖或取出时更容易发现）</div></div>` +
          `<button class="btn" data-act="findStart">开始</button></div>`);

    if (S.connected && caps.indexOf('headGestures') >= 0) {
      const status = gesture.status || (gesture.callState === 'ringing' ? '检测到来电，等待手势…' : '');
      html += card('头部手势',
        switchRow('点头 / 摇头控制来电', '来电时点头两下接听，摇头两下挂断（需通话权限）', 'set', 'headGestures', setting('headGestures', true)) +
        (status ? `<div class="line">${esc(status)}</div>` : ''));
    }

    html += card('本应用行为',
      switchRow('摘下自动暂停', '由本应用暂停 / 恢复其他应用的播放', 'set', 'earAuto', setting('earAuto', true)) +
      `<div class="row"><div class="grow"><div>刷新状态</div><div class="sub">重新请求电量与入耳状态</div></div>` +
      `<button class="btn" data-act="refresh">刷新</button></div>`);
    return html;
  }

  function renderSettings() {
    const st = S.state || {};
    const p = S.platform || {};
    let html = '';

    const pageBtn = (what, pid) =>
      `<button class="btn" data-act="page" data-what="${what}" data-pid="${pid || 0}">去设置</button>`;

    html += card('HyperOS 4 权限引导',
      `<p class="hint">${p.hyperos
        ? '检测到小米 / HyperOS 系统，以下权限需要手动开启，否则弹窗和后台运行会被拦截。'
        : '非 HyperOS 设备：以下入口在部分机型上会回退到应用详情页。'}</p>` +
      `<div class="row"><div class="grow"><div>自启动</div><div class="sub">允许开机后自动重连</div></div>${pageBtn('autostart', 1624)}</div>` +
      `<div class="row"><div class="grow"><div>后台弹出界面</div><div class="sub">开盖弹窗需要（HyperOS 默认拒绝）</div></div>${pageBtn('hyperos', 1625)}</div>` +
      `<div class="row"><div class="grow"><div>蓝牙自主重新配对</div><div class="sub">Android 17 / HyperOS 4 新增</div></div>${pageBtn('hyperos', 2297)}</div>` +
      `<div class="row"><div class="grow"><div>显示在其他应用上层</div><div class="sub">${p.overlay ? '已开启' : '未开启'}</div></div>${pageBtn('overlay', 0)}</div>` +
      `<div class="row"><div class="grow"><div>通知使用权</div><div class="sub">${p.notificationAccess ? '已开启' : '未开启'}</div></div>${pageBtn('notification', 0)}</div>` +
      `<div class="row"><div class="grow"><div>电池优化白名单</div><div class="sub">${p.batteryIgnored ? '已忽略电池优化' : '未设置'}</div></div>${pageBtn('battery', 0)}</div>`);

    html += card('本应用行为',
      switchRow('自动重连', '打开应用时自动连接上次的设备', 'set', 'autoConnect', setting('autoConnect', true)) +
      switchRow('开盖弹窗', '检测到充电盒靠近并开盖时弹出电量卡片', 'set', 'popup', setting('popup', true)) +
      switchRow('入耳自动播放', '所有耳机入耳恢复播放，全部取出暂停', 'set', 'earAuto', setting('earAuto', true)) +
      switchRow('耳机柄按键控制媒体', '单击播放/暂停、双击下一首、三击上一首、长按切换模式', 'set', 'stemKeys', setting('stemKeys', true)) +
      switchRow('连接时接管音频', '发送 OwnsConnection 请求，模仿苹果设备的行为', 'set', 'claim', setting('claim', true)) +
      switchRow('断线自动重连', '连接意外断开时自动重试（最多 5 次）；后台常驻依赖前台服务', 'set', 'autoReconnect', setting('autoReconnect', true)) +
      sliderRow('低电量提醒阈值（0 为关闭）', 'lowBattery', 0, 50, parseInt(pref(PREFS.lowBattery, '20'), 10) || 0));

    if (S.connected) {
      const singleIdx = BUTTON_KEYS.indexOf(st.singlePress);
      const doubleIdx = BUTTON_KEYS.indexOf(st.doublePress);
      const rightHeld = HOLD_KEYS.indexOf((st.pressAndHold || {}).right);
      const leftHeld = HOLD_KEYS.indexOf((st.pressAndHold || {}).left);
      html += card('耳机控制',
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">单击</div></div>` +
        choiceRow(BUTTON_LABELS, singleIdx, 'choose', (i) => `data-id="${CID.SINGLE_CLICK}" data-val="${BUTTON_VALUES[i]}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">双击</div></div>` +
        choiceRow(BUTTON_LABELS, doubleIdx, 'choose', (i) => `data-id="${CID.DOUBLE_CLICK}" data-val="${BUTTON_VALUES[i]}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">长按右耳</div></div>` +
        choiceRow(HOLD_LABELS, rightHeld, 'hold', (i) => `data-side="right" data-val="${HOLD_VALUES[i]}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">长按左耳</div></div>` +
        choiceRow(HOLD_LABELS, leftHeld, 'hold', (i) => `data-side="left" data-val="${HOLD_VALUES[i]}"`));

      const connToggles = [
        ['自动连接', CID.AUTOMATIC_CONNECTION, st.automaticConnection, '自动连接此设备'],
        ['允许自动回连', CID.ALLOW_AUTO_CONNECT, st.allowAutoConnect, '固件级的自动连接开关'],
        ['自动接听来电', CID.AUTO_ANSWER, st.autoAnswer, '来电自动接听'],
        ['软件静音', CID.SOFTWARE_MUTE, st.softwareMute, '通话中的软件静音'],
      ].filter((t) => typeof t[2] === 'boolean');
      if (connToggles.length) {
        html += card('连接与通话', connToggles.map(([label, id, val, hint]) => switchRow(label, hint, 'toggle', id, val)).join(''));
      }
      if (typeof st.crownRotation === 'string') {
        const crownIdx = ['frontToBack', 'backToFront'].indexOf(st.crownRotation);
        html += card('数码旋钮方向',
          choiceRow(['前→后', '后→前'], crownIdx, 'choose', (i) => `data-id="${CID.CROWN_ROTATION}" data-val="${i + 1}"`));
      }

      html += card('麦克风与音量',
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">通话麦克风</div></div>` +
        choiceRow(MIC_LABELS, MIC_KEYS.indexOf(st.microphone), 'choose', (i) => `data-id="${CID.MIC_MODE}" data-val="${MIC_VALUES[i]}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">音量滑动速度</div></div>` +
        choiceRow(SWIPE_SPEED_LABELS, SWIPE_SPEED_KEYS.indexOf(st.volumeSwipeSpeed), 'choose', (i) => `data-id="${CID.VOLUME_SWIPE_INTERVAL}" data-val="${i}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">双击间隔</div></div>` +
        choiceRow(PRESS_SPEED_LABELS, PRESS_SPEED_KEYS.indexOf(st.doublePressSpeed), 'choose', (i) => `data-id="${CID.DOUBLE_CLICK_INTERVAL}" data-val="${i}"`) +
        `<div class="row" style="border:0;padding-bottom:0"><div class="grow">长按持续时间</div></div>` +
        choiceRow(PRESS_SPEED_LABELS, PRESS_SPEED_KEYS.indexOf(st.holdDuration), 'choose', (i) => `data-id="${CID.CLICK_HOLD_INTERVAL}" data-val="${i}"`) +
        (typeof st.chimeVolume === 'number' ? sliderRow('提示音音量', 'chime', 0, 100, st.chimeVolume) : '') +
        (typeof st.inCaseToneVolume === 'number' ? sliderRow('入盒提示音音量', 'inCaseToneVolume', 0, 100, st.inCaseToneVolume) : ''));

      if (st.hearingAid && (typeof st.hearingAid.enrolled === 'boolean' || typeof st.hearingAid.enabled === 'boolean')) {
        html += card('助听与听力',
          `<label class="row switch"><div class="grow"><div>已录入听力图</div><div class="sub">使用听力测试结果进行补偿</div></div>` +
          `<input type="checkbox" data-input="hearing" data-field="enrolled" data-on="${st.hearingAid.enrolled ? '1' : '0'}" ${st.hearingAid.enrolled ? 'checked' : ''}></label>` +
          `<label class="row switch"><div class="grow"><div>助听器模式</div><div class="sub">把耳机当作助听器使用</div></div>` +
          `<input type="checkbox" data-input="hearing" data-field="enabled" data-on="${st.hearingAid.enabled ? '1' : '0'}" ${st.hearingAid.enabled ? 'checked' : ''}></label>`);
      }

      const eq = st.eq || {};
      html += card('均衡器',
        `<label class="row switch"><div class="grow"><div>自定义均衡器</div></div>` +
        `<input type="checkbox" data-input="eq-enable" ${eq.state === 2 ? 'checked' : ''}></label>` +
        sliderRow('低频', 'eq-low', 0, 100, typeof eq.low === 'number' ? eq.low : 50) +
        sliderRow('中频', 'eq-mid', 0, 100, typeof eq.mid === 'number' ? eq.mid : 50) +
        sliderRow('高频', 'eq-high', 0, 100, typeof eq.high === 'number' ? eq.high : 50) +
        `<div class="row end"><button class="btn primary" data-act="eqApply">应用</button></div>`);

      if (st.tone && (typeof st.tone.phone === 'boolean' || typeof st.tone.media === 'boolean')) {
        html += card('音调增强',
          `<label class="row switch"><div class="grow"><div>通话增强</div><div class="sub">电话音频均衡</div></div>` +
          `<input type="checkbox" data-input="tone-phone" ${st.tone.phone ? 'checked' : ''}></label>` +
          `<label class="row switch"><div class="grow"><div>媒体增强</div><div class="sub">媒体音频均衡</div></div>` +
          `<input type="checkbox" data-input="tone-media" ${st.tone.media ? 'checked' : ''}></label>`);
      }

      const logLines = S.log.slice(-80).reverse().map((entry) =>
        `<div class="log-line">${entry.dir === 'out' ? '→' : '←'} ${esc(entry.hex)}</div>`).join('');
      html += card('数据包日志',
        `<div class="row"><div class="grow"><div>最近的数据包</div><div class="sub">${S.log.length ? S.log.length + ' 条' : '点击查看'}</div></div>` +
        `<button class="btn" data-act="log">${S.showLog ? '收起' : '查看'}</button>` +
        `${S.showLog ? '<button class="btn" data-act="logRefresh">刷新</button>' : ''}</div>` +
        `${S.showLog ? logLines : ''}`);
    }
    html += card('关于',
      `<div class="row"><div class="grow">PodBridge</div><span class="kv">v${esc(S.appVersion || '0.1.0')}</span></div>` +
      '<p class="hint">Rust 协议核心（WebAssembly）+ WebView 界面；免 root 直连 AirPods。数据只保存在本机，不联网。</p>');
    return html;
  }

  function renderConnect() {
    const p = S.platform || {};
    const all = S.devices || [];
    const apple = all.filter((d) => d.airpods);
    const shown = S.showAllDevices ? all : apple;
    const permOk = !N || (
      ncall('hasPermission', 'android.permission.BLUETOOTH_CONNECT') === true &&
      ncall('hasPermission', 'android.permission.BLUETOOTH_SCAN') === true
    );
    const btOff = !!N && p.bluetooth === false;

    let devs;
    if (!N) devs = '<p class="muted">浏览器预览模式：没有原生蓝牙桥接。</p>';
    else if (btOff) devs = '<p class="muted">蓝牙未开启，请先打开系统蓝牙。</p>';
    else if (!shown.length) {
      devs = '<p class="muted">未发现 AirPods / Beats 设备。请先在系统“蓝牙”里配对耳机；' +
        '如果你的耳机改过名，可以点下方“显示其他设备”。</p>';
    } else {
      devs = shown.map((d) => {
        const connectingThis = S.connecting && S.address === d.address;
        const connectedThis = S.connected && S.address === d.address;
        let action;
        if (connectingThis) {
          action = '<button class="btn" data-act="cancelConnect">取消</button>';
        } else if (connectedThis) {
          action = '<button class="btn" data-act="disconnect">断开</button>';
        } else {
          action = `<button class="btn primary" data-act="connect" data-addr="${esc(d.address)}"${S.connecting ? ' disabled' : ''}>连接</button>`;
        }
        const note = d.airpods ? '' : ' · 非 AirPods，可能连不上';
        return `<div class="row"><div class="grow"><div>${esc(d.name)}</div>` +
          `<div class="sub">${esc(d.address)}${note}</div></div>${action}</div>`;
      }).join('');
    }

    const permRow = `<div class="row"><div class="grow"><div>蓝牙权限</div>` +
      `<div class="sub">${permOk ? '已授权' : '需要蓝牙连接、扫描（与定位）权限'}</div></div>` +
      `<button class="btn${permOk ? '' : ' primary'}" data-act="perm">${permOk ? '重新授权' : '授权'}</button></div>`;
    const btRow = btOff
      ? `<div class="row"><div class="grow"><div>蓝牙</div><div class="sub">未开启</div></div>` +
        '<button class="btn primary" data-act="page" data-what="bluetooth" data-pid="0">去开启</button></div>'
      : '';
    const connectingRow = S.connecting
      ? `<div class="row"><div class="grow"><div>正在连接…</div><div class="sub">${esc(S.address || '')}</div></div>` +
        '<button class="btn" data-act="cancelConnect">取消</button></div>'
      : '';
    const toggleRow = N && !btOff
      ? `<div class="row"><div class="grow sub" style="margin:0">${S.showAllDevices
          ? `显示全部已配对设备（${all.length} 个）`
          : `只显示 AirPods / Beats（${apple.length} 个）`}</div>` +
        `<button class="btn" data-act="toggleAllDevices">${S.showAllDevices ? '只看 AirPods' : '显示其他设备'}</button></div>`
      : '';

    const info = [
      ['协议核心版本', S.appVersion || '?'],
      ['控制通道', 'L2CAP PSM 0x1001'],
      ['系统', (p.release ? 'Android ' + p.release : '未知') + (p.sdk ? '（API ' + p.sdk + '）' : '')],
    ].map(([k, v]) => `<div class="row"><div class="grow">${esc(k)}</div><span class="sub">${esc(v)}</span></div>`).join('');

    const supportNote = !N ? ''
      : (p.sdk >= 37
        ? '<p class="hint">✓ 系统版本满足免 root 直连要求（Android 17 / HyperOS 4）</p>'
        : '<p class="hint">⚠ 低于 Android 17：L2CAP 0x1001 需要 Android 16 QPR3 或特定厂商 ROM，否则连接会被系统拒绝。</p>');

    return card('耳机与连接', permRow + btRow + connectingRow + devs + toggleRow) +
      card('系统与协议', info + supportNote +
        '<div class="row"><button class="btn" data-act="refresh">刷新状态</button></div>');
  }

  function render() {
    const root = document.getElementById('app');
    if (!root) return;
    const body = S.tab === 'device' ? renderDevice() : (S.tab === 'settings' ? renderSettings() : renderConnect());
    root.innerHTML =
      `<header class="topbar"><div class="brand">PodBridge</div>` +
      `<div class="conn ${S.connected ? 'ok' : (S.connecting ? 'wait' : 'off')}">` +
      `${S.connected ? '已连接' : (S.connecting ? '连接中…' : '未连接')}</div></header>` +
      `<main class="page">${body}</main>` +
      `<nav class="tabs">${tabBtn('device', '设备')}${tabBtn('settings', '设置')}${tabBtn('connect', '连接')}</nav>`;
  }

  // ----------------------------------------------------------- native events

  window.__podNative = {
    onOpen() {
      clearTimeout(connectTimer);
      connectTimer = 0;
      S.connected = true;
      S.connecting = false;
      S.error = '';
      S.reconnectAttempt = 0;
      if (S.tab === 'connect') S.tab = 'device';
      ncall('keepAlive', true);
      api.create();
      api.setClaim(setting('claim', true));
      render();
      startSession();
    },
    onPacket(hex) {
      const events = api.ingest(hex);
      for (const ev of events) handleEvent(ev);
      syncState();
    },
    onClosed(reason) {
      clearTimeout(connectTimer);
      connectTimer = 0;
      const wasConnected = S.connected;
      const wasConnecting = S.connecting;
      const wasActive = wasConnected || wasConnecting;
      stopTimers();
      gesture.active = false;
      gesture.callState = 'idle';
      gesture.status = '';
      S.connected = false;
      S.connecting = false;
      S.finding = false;
      S.scanRssi = null;
      S.error = reason || '';
      if (W) api.disconnected();
      ncall('stopScan');
      const retrying = wasActive && !S.userDisconnected && setting('autoReconnect', true)
        && S.reconnectAttempt < 5 && (wasConnected || S.reconnectAttempt > 0);
      if (retrying) {
        scheduleReconnect();
        toast(reason || (wasConnecting ? '连接失败' : '连接已断开'));
      } else {
        ncall('clearNotification');
        if (S.reconnectAttempt >= 5) {
          S.error = (reason ? reason + '；' : '') + '自动重连失败，请手动重连';
          S.reconnectAttempt = 0;
        }
        ncall('keepAlive', false);
        syncState();
        if (wasActive) toast(reason || (wasConnecting ? '连接失败' : '已断开'));
      }
    },
    onProximity(advHex, address, rssi) {
      if (rssi != null && rssi !== '') {
        S.scanRssi = { rssi: Number(rssi), at: Date.now() };
        if (S.finding) render();
      }
      handleProximity(advHex, address);
    },
    onNotificationAction(action) {
      if (action === 'cycle') cycleMode();
      else if (action === 'disconnect') disconnect();
    },
    onCallState(state) {
      const value = Number(state);
      gesture.callState = value === 1 ? 'ringing' : (value === 2 ? 'offhook' : 'idle');
      if (gesture.callState === 'ringing') {
        if (setting('headGestures', true) && S.connected) startGestureSession();
      } else if (gesture.active) {
        stopGestureSession();
        gesture.status = '';
      }
      render();
    },
    onPermissions() {
      refreshPlatform();
      render();
    },
    onResume() {
      if (!N) return;
      refreshPlatform();
      render();
    },
  };

  window.__podHandleBack = function () {
    if (S.renameOpen) {
      S.renameOpen = false;
      render();
      return true;
    }
    if (S.tab !== 'device') {
      S.tab = 'device';
      render();
      return true;
    }
    return false;
  };

  // ------------------------------------------------------------------- boot

  function bind() {
    document.addEventListener('click', (e) => {
      const target = e.target && e.target.closest ? e.target.closest('[data-act]') : null;
      if (!target) return;
      const fn = ACT[target.dataset.act];
      if (fn) {
        e.preventDefault();
        fn(target);
      }
    });
    document.addEventListener('change', onChange);
  }

  async function boot() {
    bind();
    try {
      await loadWasm();
    } catch (e) {
      const root = document.getElementById('app');
      if (root) root.innerHTML = `<div class="fatal">协议核心加载失败：${esc(e && e.message ? e.message : e)}</div>`;
      return;
    }
    S.appVersion = ncall('appVersion') || '0.1.0';
    if (N) refreshPlatform();
    render();
    if (N && setting('autoConnect', true)) {
      const saved = pref(PREFS.addr, null);
      if (saved) connect(saved);
    }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
