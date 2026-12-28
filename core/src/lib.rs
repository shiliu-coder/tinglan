//! `podcore` — the protocol core behind the Android companion app.
//!
//! AirPods expose a proprietary control channel over classic Bluetooth
//! (L2CAP, PSM 0x1001). This crate implements the wire format end to end:
//! framing ([`frame`]), the individual messages ([`message`]), typed settings
//! ([`control`]), the BLE "case opened" advertisement ([`proximity`]), and a
//! small state machine that turns inbound packets into events ([`session`]).
//!
//! Everything here is platform-independent. Two thin bridges sit on top:
//! `jni` for the Android Java host (built for `target_os = "android"`) and
//! `wasm` for the WebView UI (built for `wasm32-unknown-unknown`). The crate
//! has no dependencies.

pub mod aes;
pub mod bytes;
pub mod control;
pub mod frame;
#[cfg(not(target_arch = "wasm32"))]
pub mod jni;
pub mod json;
pub mod message;
pub mod model;
pub mod proximity;
pub mod session;
#[cfg(not(target_os = "android"))]
pub mod wasm;

/// Crate version, surfaced to the host app for diagnostics.
pub const VERSION: &str = env!("CARGO_PKG_VERSION");
