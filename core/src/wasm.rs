//! WebAssembly bridge: the same protocol core, exposed to the WebView UI.
//!
//! Built for `wasm32-unknown-unknown` without a bindgen layer. Functions use
//! the C ABI (32-bit pointers on wasm32) and exchange data through the
//! module's linear memory:
//!
//! * request bytes are placed in a buffer from [`pod_alloc`];
//! * every call that produces data returns a buffer pointer and writes its
//!   length through an out-pointer (`0` / null when there is nothing);
//! * both kinds of buffers are released with [`pod_free`].
//!
//! Structured results are JSON documents, identical to the ones the JNI
//! bridge produces. The module is also compiled on host targets so the ABI
//! can be exercised by `cargo test`.

use std::alloc::{alloc, dealloc, Layout};
use std::cell::RefCell;

use crate::control::Setting;
use crate::proximity;
use crate::session::{self, Request, Session};

thread_local! {
    static SESSION: RefCell<Session> = RefCell::new(Session::new());
}

fn with_session<T>(f: impl FnOnce(&mut Session) -> T) -> T {
    SESSION.with(|s| f(&mut s.borrow_mut()))
}

/// Allocates `len` bytes inside the module for input buffers. Null for 0.
#[no_mangle]
pub extern "C" fn pod_alloc(len: usize) -> *mut u8 {
    if len == 0 {
        return std::ptr::null_mut();
    }
    unsafe { alloc(Layout::from_size_align_unchecked(len, 1)) }
}

/// Releases a buffer from [`pod_alloc`] or returned by any `pod_*` call.
#[no_mangle]
pub extern "C" fn pod_free(ptr: *mut u8, len: usize) {
    if ptr.is_null() || len == 0 {
        return;
    }
    unsafe { dealloc(ptr, Layout::from_size_align_unchecked(len, 1)) }
}

/// Copies `bytes` into a fresh module buffer and reports its length.
fn give(bytes: Vec<u8>, out_len: *mut usize) -> *mut u8 {
    let len = bytes.len();
    unsafe {
        if !out_len.is_null() {
            *out_len = len;
        }
    }
    if len == 0 {
        return std::ptr::null_mut();
    }
    let ptr = pod_alloc(len);
    unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr, len) };
    ptr
}

fn nothing(out_len: *mut usize) -> *mut u8 {
    give(Vec::new(), out_len)
}

/// Views a caller-owned buffer; null or empty both mean "absent".
fn input<'a>(ptr: *const u8, len: usize) -> Option<&'a [u8]> {
    if ptr.is_null() || len == 0 {
        None
    } else {
        Some(unsafe { std::slice::from_raw_parts(ptr, len) })
    }
}

/// Starts a fresh session (dropping any previous state). Always returns 1.
#[no_mangle]
pub extern "C" fn pod_create() -> i32 {
    SESSION.with(|s| *s.borrow_mut() = Session::new());
    1
}

#[no_mangle]
pub extern "C" fn pod_set_claim_ownership(claim: i32) {
    with_session(|s| s.claim_ownership_on_start = claim != 0);
}

/// Frames to send after the channel opens: per step a little-endian `u32`
/// delay, a little-endian `u32` length and the frame bytes.
#[no_mangle]
pub extern "C" fn pod_startup_steps(out_len: *mut usize) -> *mut u8 {
    let bytes = with_session(|s| session::encode_steps(&s.startup_steps()));
    give(bytes, out_len)
}

/// Feeds one inbound packet; returns the events as a JSON array.
#[no_mangle]
pub extern "C" fn pod_ingest(ptr: *const u8, len: usize, out_len: *mut usize) -> *mut u8 {
    match input(ptr, len) {
        Some(sdu) => {
            let events = with_session(|s| s.ingest(sdu));
            give(session::events_json(&events).into_bytes(), out_len)
        }
        None => nothing(out_len),
    }
}

/// Sends a control command (identifier plus four value bytes).
#[no_mangle]
pub extern "C" fn pod_apply_control(id: u32, d1: u32, d2: u32, d3: u32, d4: u32, out_len: *mut usize) -> *mut u8 {
    let setting = Setting::Raw { id: id as u8, value: [d1 as u8, d2 as u8, d3 as u8, d4 as u8] };
    give(with_session(|s| s.apply(setting)), out_len)
}

/// Sends a one-shot request ([`Request`] ordinal).
#[no_mangle]
pub extern "C" fn pod_request(request: i32, out_len: *mut usize) -> *mut u8 {
    match Request::from_i32(request) {
        Some(request) => give(with_session(|s| s.request(request)), out_len),
        None => nothing(out_len),
    }
}

/// Renames the accessory; the name is UTF-8 in module memory.
#[no_mangle]
pub extern "C" fn pod_rename(ptr: *const u8, len: usize, out_len: *mut usize) -> *mut u8 {
    match input(ptr, len) {
        Some(bytes) => {
            let name = String::from_utf8_lossy(bytes).into_owned();
            give(with_session(|s| s.rename(&name)), out_len)
        }
        None => nothing(out_len),
    }
}

/// Three-band custom equalizer, levels clamped to 0..=100.
#[no_mangle]
pub extern "C" fn pod_set_eq(enabled: i32, low: i32, mid: i32, high: i32, out_len: *mut usize) -> *mut u8 {
    let clamp = |v: i32| v.clamp(0, 100) as u8;
    give(with_session(|s| s.set_eq(enabled != 0, clamp(low), clamp(mid), clamp(high))), out_len)
}

/// Headphone accommodation. `eq` must point at 32 bytes: eight little-endian
/// `f32` gains.
#[no_mangle]
pub extern "C" fn pod_set_tone(phone: i32, media: i32, eq_ptr: *const u8, eq_len: usize, out_len: *mut usize) -> *mut u8 {
    let Some(bytes) = input(eq_ptr, eq_len) else {
        return nothing(out_len);
    };
    if bytes.len() != 32 {
        return nothing(out_len);
    }
    let mut gains = [0f32; 8];
    for (i, gain) in gains.iter_mut().enumerate() {
        *gain = f32::from_le_bytes(bytes[4 * i..4 * i + 4].try_into().unwrap());
    }
    give(with_session(|s| s.set_tone(phone != 0, media != 0, &gains)), out_len)
}

/// Marks the accessory as disconnected; per-connection state is dropped.
#[no_mangle]
pub extern "C" fn pod_disconnected() {
    with_session(|s| s.disconnected());
}

/// Device state as JSON.
#[no_mangle]
pub extern "C" fn pod_state(out_len: *mut usize) -> *mut u8 {
    give(with_session(|s| s.state.to_json().into_bytes()), out_len)
}

/// Proximity keys as `{"irk":"HEX…","encKey":"HEX…"}`; never in `pod_state`.
#[no_mangle]
pub extern "C" fn pod_keys(out_len: *mut usize) -> *mut u8 {
    give(with_session(|s| s.state.keys_json().into_bytes()), out_len)
}

/// Last `max` packet-log entries as a JSON array.
#[no_mangle]
pub extern "C" fn pod_packet_log(max: usize, out_len: *mut usize) -> *mut u8 {
    give(with_session(|s| s.packet_log_json(max).into_bytes()), out_len)
}

/// Decodes a BLE proximity advertisement into the shared JSON document.
/// Null / zero-length buffers mean "absent" for every optional argument.
#[no_mangle]
pub extern "C" fn pod_proximity(
    adv_ptr: *const u8,
    adv_len: usize,
    key_ptr: *const u8,
    key_len: usize,
    irk_ptr: *const u8,
    irk_len: usize,
    rpa_ptr: *const u8,
    rpa_len: usize,
    out_len: *mut usize,
) -> *mut u8 {
    let out = proximity::analyze(
        input(adv_ptr, adv_len),
        input(key_ptr, key_len),
        input(irk_ptr, irk_len),
        input(rpa_ptr, rpa_len),
    );
    give(out, out_len)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bytes::{hex, parse_hex};

    /// Copies `bytes` into module memory and returns (ptr, len).
    fn put(bytes: &[u8]) -> (*mut u8, usize) {
        let ptr = pod_alloc(bytes.len());
        unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr, bytes.len()) };
        (ptr, bytes.len())
    }

    /// Copies a returned buffer out and frees it.
    unsafe fn take(ptr: *mut u8, len: usize) -> Vec<u8> {
        let v = if ptr.is_null() || len == 0 { Vec::new() } else { std::slice::from_raw_parts(ptr, len).to_vec() };
        pod_free(ptr, len);
        v
    }

    /// Runs `f` and returns its output as text.
    fn call_text(f: impl FnOnce(*mut usize) -> *mut u8) -> String {
        let mut len = 0usize;
        let ptr = f(&mut len);
        String::from_utf8(unsafe { take(ptr, len) }).unwrap()
    }

    /// Splits the packed startup-step buffer: (delay_ms, frame) pairs.
    fn decode_steps(bytes: &[u8]) -> Vec<(u32, Vec<u8>)> {
        let mut out = Vec::new();
        let mut rest = bytes;
        while rest.len() >= 8 {
            let delay = u32::from_le_bytes(rest[0..4].try_into().unwrap());
            let len = u32::from_le_bytes(rest[4..8].try_into().unwrap()) as usize;
            out.push((delay, rest[8..8 + len].to_vec()));
            rest = &rest[8 + len..];
        }
        assert!(rest.is_empty());
        out
    }

    #[test]
    fn alloc_free_roundtrip() {
        let ptr = pod_alloc(16);
        assert!(!ptr.is_null());
        unsafe {
            std::ptr::write_bytes(ptr, 0xAB, 16);
            assert_eq!(std::slice::from_raw_parts(ptr, 16), &[0xAB; 16]);
        }
        pod_free(ptr, 16);
        assert!(pod_alloc(0).is_null());
        pod_free(std::ptr::null_mut(), 0);
        pod_free(std::ptr::null_mut(), 5);
    }

    #[test]
    fn full_session_flow_through_the_c_api() {
        assert_eq!(pod_create(), 1);
        pod_set_claim_ownership(1);

        // Startup steps: 13 frames, the handshake first with no delay.
        let mut len = 0usize;
        let ptr = pod_startup_steps(&mut len);
        let raw = unsafe { take(ptr, len) };
        let steps = decode_steps(&raw);
        assert_eq!(steps.len(), 13);
        assert_eq!(hex(&steps[0].1), "00000400010002000000000000000000");
        assert_eq!(steps[0].0, 0);

        // Battery packet → events JSON.
        let packet = parse_hex("04 00 04 00 04 00 01 04 01 55 02 01").unwrap();
        let (pp, pl) = put(&packet);
        let mut events_len = 0usize;
        let ev_ptr = pod_ingest(pp, pl, &mut events_len);
        pod_free(pp, pl);
        let events = String::from_utf8(unsafe { take(ev_ptr, events_len) }).unwrap();
        assert!(events.starts_with(r#"[{"type":"battery","battery":{"single":null,"left":{"component":"left","level":85"#), "{events}");

        // A null packet produces nothing.
        let mut nul_len = 99usize;
        let nul_ptr = pod_ingest(std::ptr::null(), 0, &mut nul_len);
        assert!(nul_ptr.is_null());
        assert_eq!(nul_len, 0);

        // Settings go out as frames.
        let mut out_len = 0usize;
        let frame = unsafe { take(pod_apply_control(0x0D, 2, 0, 0, 0, &mut out_len), out_len) };
        assert_eq!(hex(&frame), "0400040009000D02000000");
        let frame = unsafe { take(pod_request(Request::ClaimOwnership as i32, &mut out_len), out_len) };
        assert_eq!(hex(&frame), "0400040009000601000000");
        let bad = pod_request(99, &mut out_len);
        assert!(bad.is_null());
        assert_eq!(out_len, 0);

        // State reflects the applied mode; keys are still empty.
        let state = call_text(|l| pod_state(l));
        assert!(state.contains(r#""listeningMode":"anc""#), "{state}");
        assert!(state.contains(r#""ownsConnection":true"#), "{state}");
        assert_eq!(call_text(|l| pod_keys(l)), r#"{"irk":null,"encKey":null}"#);

        // Magic keys arrive → keys document carries them, state does not.
        let keys = parse_hex("04 00 04 00 31 00 02 01 00 02 00 AA BB 04 00 02 00 CC DD").unwrap();
        let (kp, kl) = put(&keys);
        let ev = pod_ingest(kp, kl, &mut events_len);
        pod_free(kp, kl);
        assert!(String::from_utf8(unsafe { take(ev, events_len) }).unwrap().contains("magicKeys"));
        assert_eq!(call_text(|l| pod_keys(l)), r#"{"irk":"AABB","encKey":"CCDD"}"#);

        // Rename: UTF-8 in, frame out.
        let (np, nl) = put("我的耳机".as_bytes());
        let frame = unsafe { take(pod_rename(np, nl, &mut out_len), out_len) };
        pod_free(np, nl);
        assert_eq!(hex(&frame), "040004001A00010C00E68891E79A84E880B3E69CBA");
        let state = call_text(|l| pod_state(l));
        assert!(state.contains(r#""name":"我的耳机""#), "{state}");

        // EQ clamps levels.
        let frame = unsafe { take(pod_set_eq(1, 250, -5, 60, &mut out_len), out_len) };
        assert_eq!(hex(&frame), "0400040063000500010264003C");
        let frame = unsafe { take(pod_set_eq(1, 1, 1, 1, &mut out_len), out_len) };
        assert_eq!(hex(&frame), "04000400630005000102010101");

        // Tone needs exactly 32 bytes of gains.
        let mut gains = Vec::new();
        for g in [0.0f32, 10.0, 20.0, 30.0, 40.0, 50.0, 60.0, 70.0] {
            gains.extend_from_slice(&g.to_le_bytes());
        }
        let (gp, gl) = put(&gains);
        let frame = unsafe { take(pod_set_tone(1, 0, gp, gl, &mut out_len), out_len) };
        pod_free(gp, gl);
        assert_eq!(frame.len(), 140);
        assert_eq!(hex(&frame[..12]), "040004005300840002020100");
        let (sp, sl) = put(&[0u8; 31]);
        let frame = pod_set_tone(1, 0, sp, sl, &mut out_len);
        assert!(frame.is_null());
        pod_free(sp, sl);

        // Packet log carries the traffic (bounded by `max`).
        let log = call_text(|l| pod_packet_log(5, l));
        assert!(log.starts_with("[{") && log.contains(r#""dir":"out""#), "{log}");
        assert_eq!(log.matches("\"t\":").count(), 5);

        // Proximity: 27-byte ad, no key → coarse levels, nothing verified.
        let mut adv = vec![0x07, 0x19, 1, 0x24, 0x20, 0x20, 0x00, 0x00, 0x0F, 0x00, 0x05];
        adv.extend_from_slice(&[0u8; 16]);
        let (ap, al) = put(&adv);
        let doc = call_text(|l| pod_proximity(ap, al, std::ptr::null(), 0, std::ptr::null(), 0, std::ptr::null(), 0, l));
        pod_free(ap, al);
        assert!(doc.starts_with(r#"{"ok":true,"addressVerified":null,"ad":"#), "{doc}");
        // Missing advertisement is an error document, not a crash.
        let doc = call_text(|l| pod_proximity(std::ptr::null(), 0, std::ptr::null(), 0, std::ptr::null(), 0, std::ptr::null(), 0, l));
        assert_eq!(doc, r#"{"ok":false,"error":"advertisement is null"}"#);

        pod_disconnected();
        let state = call_text(|l| pod_state(l));
        assert!(state.contains(r#""listeningMode":null"#), "{state}");
        assert!(state.contains(r#"我的耳机"#), "identity survives a disconnect: {state}");
    }

    #[test]
    fn create_resets_previous_state() {
        pod_create();
        let (pp, pl) = put(&parse_hex("04 00 04 00 09 00 0D 03 00 00 00").unwrap());
        let mut ev_len = 0usize;
        let ev = pod_ingest(pp, pl, &mut ev_len);
        pod_free(pp, pl);
        unsafe { take(ev, ev_len) };
        assert!(call_text(|l| pod_state(l)).contains(r#""listeningMode":"transparency""#));
        pod_create();
        let state = call_text(|l| pod_state(l));
        assert!(state.contains(r#""listeningMode":null"#), "{state}");
        assert!(state.contains(r#""unknownPackets":0"#), "{state}");
    }
}
