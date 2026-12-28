// End-to-end check of the deployed wasm module (web/core.wasm): same calling
// convention the web UI uses. Run: node test/wasm-test.mjs
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const bytes = fs.readFileSync(path.join(root, 'web/core.wasm'));
const NOW = 1700000000000;

const { instance } = await WebAssembly.instantiate(bytes, { env: { pod_host_now_ms: () => NOW } });
const W = instance.exports;

const enc = new TextEncoder();
const dec = new TextDecoder();

function allocBuf(arr) {
  if (!arr || arr.length === 0) return { ptr: 0, len: 0 };
  const ptr = W.pod_alloc(arr.length);
  new Uint8Array(W.memory.buffer, ptr, arr.length).set(arr);
  return { ptr, len: arr.length };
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
const outText = (fn) => { const b = out(fn); return b ? dec.decode(b) : null; };
const outJson = (fn) => JSON.parse(outText(fn));
function withInput(arr, fn) {
  const buf = allocBuf(arr);
  try { return out((lp) => fn(buf.ptr, buf.len, lp)); } finally { if (buf.ptr) W.pod_free(buf.ptr, buf.len); }
}
const hex = (b) => Array.from(b).map((x) => x.toString(16).padStart(2, '0')).join('').toUpperCase();
const fromHex = (h) => Uint8Array.from(h.replace(/\s+/g, '').match(/../g).map((x) => parseInt(x, 16)));

let passed = 0;
function check(name, fn) {
  fn();
  passed++;
  console.log(`ok ${passed} - ${name}`);
}

check('exports', () => {
  for (const name of ['pod_create', 'pod_alloc', 'pod_free', 'pod_startup_steps', 'pod_ingest', 'pod_apply_control',
    'pod_request', 'pod_rename', 'pod_set_eq', 'pod_set_tone', 'pod_disconnected', 'pod_state', 'pod_keys',
    'pod_packet_log', 'pod_proximity', 'pod_set_claim_ownership']) {
    assert.equal(typeof W[name], 'function', name);
  }
});

check('startup steps: 13 frames, handshake first', () => {
  assert.equal(W.pod_create(), 1);
  const raw = out((lp) => W.pod_startup_steps(lp));
  const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
  const steps = [];
  let i = 0;
  while (i + 8 <= raw.length) {
    const delay = view.getUint32(i, true);
    const len = view.getUint32(i + 4, true);
    i += 8;
    steps.push({ delay, frame: hex(raw.subarray(i, i + len)) });
    i += len;
  }
  assert.equal(i, raw.length);
  assert.equal(steps.length, 13);
  assert.equal(steps[0].delay, 0);
  assert.equal(steps[0].frame, '00000400010002000000000000000000');
  assert.equal(steps[1].frame, '040004004D00D700000000000000');
  assert.equal(steps[9].frame, '0400040009000601000000');
});

check('battery packet → events and state', () => {
  const ev = outJson((lp) => {
    const p = allocBuf(fromHex('040004000400010401550201'));
    const r = W.pod_ingest(p.ptr, p.len, lp);
    W.pod_free(p.ptr, p.len);
    return r;
  });
  assert.equal(ev[0].type, 'battery');
  assert.equal(ev[0].battery.left.level, 85);
  const st = outJson((lp) => W.pod_state(lp));
  assert.equal(st.battery.left.level, 85);
  assert.equal(st.battery.left.charging, false);
  assert.equal(st.battery.left.status, 'discharging');
  assert.equal(st.ear.summary, 'unknown');
  assert.equal(st.name, 'AirPods');
});

check('control commands, requests and state mirror', () => {
  const frame = hex(out((lp) => W.pod_apply_control(0x0D, 2, 0, 0, 0, lp)));
  assert.equal(frame, '0400040009000D02000000');
  const claim = hex(out((lp) => W.pod_request(7, lp)));
  assert.equal(claim, '0400040009000601000000');
  assert.equal(out((lp) => W.pod_request(99, lp)), null);
  const st = outJson((lp) => W.pod_state(lp));
  assert.equal(st.listeningMode, 'anc');
  assert.equal(st.ownsConnection, true);
});

check('magic keys stay out of the state document', () => {
  const keysPacket = fromHex('0400040031000201000200AABB04000200CCDD');
  withInput(keysPacket, (p, l, lp) => W.pod_ingest(p, l, lp));
  const keys = outJson((lp) => W.pod_keys(lp));
  assert.deepEqual(keys, { irk: 'AABB', encKey: 'CCDD' });
  const st = JSON.stringify(outJson((lp) => W.pod_state(lp)));
  assert.ok(!st.includes('AABB') && !st.includes('CCDD'));
});

check('rename with UTF-8 and EQ/tone helpers', () => {
  const rename = hex(withInput(enc.encode('我的耳机'), (p, l, lp) => W.pod_rename(p, l, lp)));
  assert.equal(rename, '040004001A00010C00E68891E79A84E880B3E69CBA');
  assert.equal(outJson((lp) => W.pod_state(lp)).name, '我的耳机');

  const eq = hex(out((lp) => W.pod_set_eq(1, 250, -5, 60, lp)));
  assert.equal(eq, '0400040063000500010264003C');

  const gains = new Uint8Array(32);
  const view = new DataView(gains.buffer);
  [0, 10, 20, 30, 40, 50, 60, 70].forEach((g, i) => view.setFloat32(i * 4, g, true));
  const tone = withInput(gains, (p, l, lp) => W.pod_set_tone(1, 0, p, l, lp));
  assert.equal(tone.length, 140);
  assert.equal(hex(tone.subarray(0, 12)), '040004005300840002020100');
  const short = allocBuf(new Uint8Array(31));
  assert.equal(W.pod_set_tone(1, 0, short.ptr, short.len, 0), 0);
  W.pod_free(short.ptr, short.len);
});

check('packet log is bounded and chunked', () => {
  const log = outJson((lp) => W.pod_packet_log(5, lp));
  assert.equal(log.length, 5);
  assert.equal(log[0].t, NOW);
  assert.ok(log.some((e) => e.dir === 'out'));
  const full = outJson((lp) => W.pod_packet_log(200, lp));
  assert.ok(full.some((e) => e.hex === '040004001A00010C00E68891E79A84E880B3E69CBA'), 'rename frame in log');
  assert.ok(full.some((e) => e.dir === 'in' && e.hex === '040004000400010401550201'), 'battery frame in log');
});

check('proximity document', () => {
  const adv = fromHex('071901242020000000000F0005' + '00'.repeat(16));
  const doc = outJson((lp) => {
    const p = allocBuf(adv);
    const r = W.pod_proximity(p.ptr, p.len, 0, 0, 0, 0, 0, 0, lp);
    W.pod_free(p.ptr, p.len);
    return r;
  });
  assert.equal(doc.ok, true);
  assert.equal(doc.addressVerified, null);
  assert.equal(doc.ad.lidOpen, true);
  assert.equal(doc.ad.precise, false);
  assert.equal(doc.ad.modelId, 9248);
  assert.equal(doc.ad.model.kind, 'airpodspro2usbc');
  const err = outText((lp) => W.pod_proximity(0, 0, 0, 0, 0, 0, 0, 0, lp));
  assert.equal(err, '{"ok":false,"error":"advertisement is null"}');
});

check('disconnect keeps identity, clears connection state', () => {
  W.pod_disconnected();
  const st = outJson((lp) => W.pod_state(lp));
  assert.equal(st.listeningMode, null);
  assert.equal(st.battery.left, null);
  assert.equal(st.name, '我的耳机');
});

console.log(`\n${passed} passed`);
