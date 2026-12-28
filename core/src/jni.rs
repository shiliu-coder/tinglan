//! JNI bridge for the Android host app.
//!
//! The surface is deliberately small: the host passes byte arrays in and gets
//! byte arrays out, with JSON documents for everything structured. That
//! keeps the Kotlin side free of object marshalling and makes every call easy
//! to log. JNI itself is bound by hand — the function table layout is fixed
//! by the JNI specification — so the crate stays dependency-free.
//!
//! Every entry point catches panics: a bug in the protocol core must degrade
//! to an empty answer, never unwind into the Java VM.

#![allow(non_camel_case_types)]

use std::ffi::{c_char, c_void, CStr};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, MutexGuard};

use crate::session::{self, Request, Session};

// ---- JNI types (the subset this bridge uses) -------------------------------

pub type jint = i32;
pub type jlong = i64;
pub type jsize = jint;
pub type jboolean = u8;
pub type jbyte = i8;
pub type jobject = *mut c_void;
pub type jclass = jobject;
pub type jstring = jobject;
pub type jarray = jobject;
pub type jbyteArray = jarray;
pub type jobjectArray = jarray;
pub type jmethodID = *mut c_void;

/// Argument union for the `...MethodA` call variants.
#[repr(C)]
#[derive(Clone, Copy)]
pub union jvalue {
    pub z: jboolean,
    pub b: jbyte,
    pub c: u16,
    pub s: i16,
    pub i: jint,
    pub j: jlong,
    pub f: f32,
    pub d: f64,
    pub l: jobject,
}

/// A slot in a JNI function table; the real signature depends on the slot.
pub type RawFn = unsafe extern "system" fn();

/// Entries in the JNI function table (through `GetObjectRefType`).
pub const JNI_TABLE_LEN: usize = 233;

/// The table behind a `JNIEnv *`.
#[repr(C)]
pub struct JniTable {
    pub f: [RawFn; JNI_TABLE_LEN],
}

pub type JNIEnv = *mut JniTable;

/// Entries in the `JNIInvokeInterface_` table.
pub const VM_TABLE_LEN: usize = 9;

/// The table behind a `JavaVM *`.
#[repr(C)]
pub struct VmTable {
    pub f: [RawFn; VM_TABLE_LEN],
}

pub type JavaVM = *mut VmTable;

/// Function table slots, by declaration order in `jni.h`.
pub mod slot {
    pub const FIND_CLASS: usize = 6;
    pub const EXCEPTION_CLEAR: usize = 17;
    pub const DELETE_LOCAL_REF: usize = 23;
    pub const GET_METHOD_ID: usize = 33;
    pub const CALL_VOID_METHOD_A: usize = 63;
    pub const GET_STATIC_METHOD_ID: usize = 113;
    pub const CALL_STATIC_OBJECT_METHOD_A: usize = 116;
    pub const NEW_STRING_UTF: usize = 167;
    pub const GET_STRING_UTF_CHARS: usize = 169;
    pub const RELEASE_STRING_UTF_CHARS: usize = 170;
    pub const GET_ARRAY_LENGTH: usize = 171;
    pub const NEW_BYTE_ARRAY: usize = 176;
    pub const GET_BYTE_ARRAY_REGION: usize = 200;
    pub const SET_BYTE_ARRAY_REGION: usize = 208;
    pub const GET_JAVA_VM: usize = 219;
    pub const EXCEPTION_CHECK: usize = 228;
}

/// `JavaVM` function table slots.
pub mod vm_slot {
    pub const ATTACH_CURRENT_THREAD: usize = 5;
    pub const DETACH_CURRENT_THREAD: usize = 6;
}

/// Reads the function stored in a table slot.
///
/// # Safety
/// `table` must point at a valid table with more than `idx` entries, and the
/// slot must hold a function whose signature is exactly `T`.
pub unsafe fn table_fn<T: Copy>(table: *const RawFn, idx: usize) -> T {
    std::mem::transmute_copy(&*table.add(idx))
}

/// Raw pointer that may be carried onto another thread. The VM handle and
/// JNI local references stay valid for the duration of a call.
/// Raw pointer wrapper: `Send` so it can cross into a worker thread, and
/// `Sync` so test fixtures can hold it in a static.
struct SendPtr<T>(T);

unsafe impl<T> Send for SendPtr<T> {}
unsafe impl<T> Sync for SendPtr<T> {}

impl<T> SendPtr<T> {
    fn take(self) -> T {
        self.0
    }
}

/// Thin wrapper over the few JNI calls the bridge makes.
#[derive(Clone, Copy)]
pub struct Env(pub JNIEnv);

impl Env {
    /// `None` when the array is null.
    pub unsafe fn get_byte_array(self, array: jbyteArray) -> Option<Vec<u8>> {
        if array.is_null() {
            return None;
        }
        let table = (*self.0).f.as_ptr();
        let get_len: unsafe extern "system" fn(JNIEnv, jbyteArray) -> jsize = table_fn(table, slot::GET_ARRAY_LENGTH);
        let len = get_len(self.0, array);
        if len <= 0 {
            return Some(Vec::new());
        }
        let mut out = vec![0u8; len as usize];
        let read: unsafe extern "system" fn(JNIEnv, jbyteArray, jsize, jsize, *mut jbyte) =
            table_fn(table, slot::GET_BYTE_ARRAY_REGION);
        read(self.0, array, 0, len, out.as_mut_ptr().cast());
        Some(out)
    }

    /// Copies `data` into a new Java byte array (empty arrays included).
    pub unsafe fn new_byte_array(self, data: &[u8]) -> jbyteArray {
        let table = (*self.0).f.as_ptr();
        let new: unsafe extern "system" fn(JNIEnv, jsize) -> jbyteArray = table_fn(table, slot::NEW_BYTE_ARRAY);
        let array = new(self.0, data.len() as jsize);
        if array.is_null() || data.is_empty() {
            return array;
        }
        let set: unsafe extern "system" fn(JNIEnv, jbyteArray, jsize, jsize, *const jbyte) =
            table_fn(table, slot::SET_BYTE_ARRAY_REGION);
        set(self.0, array, 0, data.len() as jsize, data.as_ptr().cast());
        array
    }

    /// Reads a string. JNI hands out modified UTF-8; plain ASCII is exact,
    /// other text is read leniently.
    pub unsafe fn get_string(self, string: jstring) -> Option<String> {
        if string.is_null() {
            return None;
        }
        let table = (*self.0).f.as_ptr();
        let get: unsafe extern "system" fn(JNIEnv, jstring, *mut jbyte) -> *const c_char =
            table_fn(table, slot::GET_STRING_UTF_CHARS);
        let ptr = get(self.0, string, std::ptr::null_mut());
        if ptr.is_null() {
            return None;
        }
        let text = CStr::from_ptr(ptr).to_string_lossy().into_owned();
        let release: unsafe extern "system" fn(JNIEnv, jstring, *const c_char) =
            table_fn(table, slot::RELEASE_STRING_UTF_CHARS);
        release(self.0, string, ptr);
        Some(text)
    }

    pub unsafe fn new_string(self, text: &str) -> jstring {
        // A C string cannot carry an embedded NUL.
        let terminated = format!("{}\0", text.split('\0').next().unwrap_or(""));
        let table = (*self.0).f.as_ptr();
        let new: unsafe extern "system" fn(JNIEnv, *const c_char) -> jstring = table_fn(table, slot::NEW_STRING_UTF);
        new(self.0, terminated.as_ptr().cast())
    }
}

// ---- session handles -------------------------------------------------------

struct Handle {
    session: Mutex<Session>,
}

/// Locks a session; a poisoned mutex still yields usable state.
fn locked(handle: &Handle) -> MutexGuard<'_, Session> {
    handle.session.lock().unwrap_or_else(|e| e.into_inner())
}

/// Runs `f`, falling back to `default` if it panics.
fn guarded<T>(default: T, f: impl FnOnce() -> T) -> T {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(value) => value,
        Err(_) => default,
    }
}

/// Applies `f` to the session behind `ptr`; the null handle yields `default`.
///
/// # Safety
/// `ptr` must be 0 or a live handle from `nativeCreateSession` that no other
/// thread has passed to `nativeDestroySession`.
unsafe fn with_session<T>(ptr: jlong, default: T, f: impl FnOnce(&mut Session) -> T) -> T {
    if ptr == 0 {
        return default;
    }
    let handle = &*(ptr as *const Handle);
    guarded(default, || f(&mut locked(handle)))
}

// ---- exported functions (class com.podbridge.app.core.NativeKt) ------------

/// The crate version, for "about" screens and logs.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeVersion(env: JNIEnv, _class: jclass) -> jstring {
    unsafe { guarded(std::ptr::null_mut(), || Env(env).new_string(crate::VERSION)) }
}

/// Creates a session and returns its handle, or 0 on failure.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeCreateSession(_env: JNIEnv, _class: jclass) -> jlong {
    guarded(0, || Box::into_raw(Box::new(Handle { session: Mutex::new(Session::new()) })) as jlong)
}

/// Frees a session. Passing 0 is allowed.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeDestroySession(_env: JNIEnv, _class: jclass, ptr: jlong) {
    unsafe {
        if ptr != 0 {
            drop(Box::from_raw(ptr as *mut Handle));
        }
    }
}

/// Whether the startup sequence claims the audio route.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeSetClaimOwnership(
    _env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    claim: jboolean,
) {
    unsafe { with_session(ptr, (), |s| s.claim_ownership_on_start = claim != 0) }
}

/// Frames to send after the channel opens, packed as [`session::encode_steps`]
/// describes: per step a `u32` delay, a `u32` length and the frame bytes.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeStartupSteps(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
) -> jbyteArray {
    unsafe {
        let bytes = with_session(ptr, Vec::new(), |s| session::encode_steps(&s.startup_steps()));
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&bytes))
    }
}

/// Feeds one inbound packet and returns a JSON array of events.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeIngest(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    sdu: jbyteArray,
) -> jbyteArray {
    unsafe {
        let e = Env(env);
        let input = guarded(None, || e.get_byte_array(sdu));
        let events = match input {
            Some(bytes) => with_session(ptr, Vec::new(), |s| s.ingest(&bytes)),
            None => Vec::new(),
        };
        let out = session::events_json(&events).into_bytes();
        guarded(std::ptr::null_mut(), || e.new_byte_array(&out))
    }
}

/// Applies a control command given as identifier plus four raw value bytes.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeApplyControl(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    id: jint,
    d1: jint,
    d2: jint,
    d3: jint,
    d4: jint,
) -> jbyteArray {
    unsafe {
        let setting = crate::control::Setting::Raw { id: id as u8, value: [d1 as u8, d2 as u8, d3 as u8, d4 as u8] };
        let out = with_session(ptr, Vec::new(), |s| s.apply(setting));
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// Sends a one-shot request, by [`Request`] ordinal.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeRequest(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    request: jint,
) -> jbyteArray {
    unsafe {
        let out = match Request::from_i32(request) {
            Some(request) => with_session(ptr, Vec::new(), |s| s.request(request)),
            None => Vec::new(),
        };
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// Renames the accessory.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeRename(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    name: jstring,
) -> jbyteArray {
    unsafe {
        let e = Env(env);
        let name = guarded(None, || e.get_string(name));
        let out = match name {
            Some(name) => with_session(ptr, Vec::new(), |s| s.rename(&name)),
            None => Vec::new(),
        };
        guarded(std::ptr::null_mut(), || e.new_byte_array(&out))
    }
}

/// Sets headphone accommodation. `eq` carries eight little-endian `f32`
/// gains (32 bytes); any other size is rejected.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeSetTone(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    phone: jboolean,
    media: jboolean,
    eq: jbyteArray,
) -> jbyteArray {
    unsafe {
        let e = Env(env);
        let eq = guarded(None, || e.get_byte_array(eq));
        let gains = match eq {
            Some(bytes) if bytes.len() == 32 => {
                let mut gains = [0f32; 8];
                for (i, gain) in gains.iter_mut().enumerate() {
                    *gain = f32::from_le_bytes(bytes[4 * i..4 * i + 4].try_into().unwrap());
                }
                Some(gains)
            }
            _ => None,
        };
        let out = match gains {
            Some(gains) => with_session(ptr, Vec::new(), |s| s.set_tone(phone != 0, media != 0, &gains)),
            None => Vec::new(),
        };
        guarded(std::ptr::null_mut(), || e.new_byte_array(&out))
    }
}

/// Sets the three-band custom equalizer (levels 0-100).
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeSetEq(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    enabled: jboolean,
    low: jint,
    mid: jint,
    high: jint,
) -> jbyteArray {
    unsafe {
        let level = |v: jint| v.clamp(0, 100) as u8;
        let out = with_session(ptr, Vec::new(), |s| s.set_eq(enabled != 0, level(low), level(mid), level(high)));
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// Marks the accessory as disconnected; drops per-connection state.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeDisconnected(_env: JNIEnv, _class: jclass, ptr: jlong) {
    unsafe { with_session(ptr, (), Session::disconnected) }
}

/// The device state as JSON.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeState(env: JNIEnv, _class: jclass, ptr: jlong) -> jbyteArray {
    unsafe {
        let out = with_session(ptr, Vec::new(), |s| s.state.to_json().into_bytes());
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// The accessory's proximity keys as `{"irk": "HEX…", "encKey": "HEX…"}`,
/// `null` while unknown. Kept out of the state document so it never ends up
/// in logs or bug reports by accident.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeKeys(env: JNIEnv, _class: jclass, ptr: jlong) -> jbyteArray {
    unsafe {
        let out = with_session(ptr, Vec::new(), |s| s.state.keys_json().into_bytes());
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// The last `max` packet-log entries as a JSON array.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativePacketLog(
    env: JNIEnv,
    _class: jclass,
    ptr: jlong,
    max: jint,
) -> jbyteArray {
    unsafe {
        let out = with_session(ptr, Vec::new(), |s| s.packet_log_json(max.max(0) as usize).into_bytes());
        guarded(std::ptr::null_mut(), || Env(env).new_byte_array(&out))
    }
}

/// Parses a BLE proximity advertisement into a JSON document.
///
/// `rpa` is the advertiser's six address bytes (most-significant first).
/// When `irk` and `rpa` are both present the document reports whether the
/// address resolves (`addressVerified`), and only then is `enc_key` used to
/// decrypt the exact battery block — decrypting with the wrong key would
/// yield plausible-looking garbage.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeProximity(
    env: JNIEnv,
    _class: jclass,
    adv: jbyteArray,
    enc_key: jbyteArray,
    irk: jbyteArray,
    rpa: jbyteArray,
) -> jbyteArray {
    unsafe {
        let e = Env(env);
        let adv = guarded(None, || e.get_byte_array(adv));
        let enc_key = guarded(None, || e.get_byte_array(enc_key));
        let irk = guarded(None, || e.get_byte_array(irk));
        let rpa = guarded(None, || e.get_byte_array(rpa));
        let out = crate::proximity::analyze(adv.as_deref(), enc_key.as_deref(), irk.as_deref(), rpa.as_deref());
        guarded(std::ptr::null_mut(), || e.new_byte_array(&out))
    }
}

/// Grants hidden-API exemptions through `VMRuntime.setHiddenApiExemptions`.
///
/// Only the fallback transport path needs this, on Android releases where
/// the public L2CAP API is not enough. The call is made from a freshly
/// attached native thread, which is what makes the runtime accept it.
#[no_mangle]
pub extern "system" fn Java_com_podbridge_app_core_NativeKt_nativeSetHiddenApiExemptions(
    env: JNIEnv,
    _class: jclass,
    prefixes: jobjectArray,
) -> jboolean {
    unsafe { guarded(0, || u8::from(set_hidden_api_exemptions(env, prefixes).is_ok())) }
}

/// # Safety
/// `env` must be a valid JNI environment on a thread with the VM attached,
/// and `prefixes` a live `String[]` local reference.
unsafe fn set_hidden_api_exemptions(env: JNIEnv, prefixes: jobjectArray) -> Result<(), &'static str> {
    if prefixes.is_null() {
        return Err("prefixes array is null");
    }
    let table = (*env).f.as_ptr();
    let get_vm: unsafe extern "system" fn(JNIEnv, *mut JavaVM) -> jint = table_fn(table, slot::GET_JAVA_VM);
    let mut vm: JavaVM = std::ptr::null_mut();
    if get_vm(env, &mut vm) != 0 || vm.is_null() {
        return Err("could not obtain the Java VM");
    }

    let vm = SendPtr(vm);
    let prefixes = SendPtr(prefixes);
    std::thread::spawn(move || {
        // Consuming the wrappers makes the closure capture them whole, which
        // is what carries the raw pointers across the thread boundary.
        let vm = vm.take();
        let prefixes = prefixes.take();
        let table = (*vm).f.as_ptr();
        let attach: unsafe extern "system" fn(JavaVM, *mut JNIEnv, *mut c_void) -> jint =
            table_fn(table, vm_slot::ATTACH_CURRENT_THREAD);
        let mut attached: JNIEnv = std::ptr::null_mut();
        if attach(vm, &mut attached, std::ptr::null_mut()) != 0 || attached.is_null() {
            return Err("could not attach the worker thread");
        }
        let outcome = run_exemption(attached, prefixes);
        let detach: unsafe extern "system" fn(JavaVM) -> jint = table_fn(table, vm_slot::DETACH_CURRENT_THREAD);
        detach(vm);
        outcome
    })
    .join()
    .unwrap_or(Err("exemption worker thread panicked"))
}

/// # Safety
/// `env` must be valid; `prefixes` a live `String[]` local reference.
unsafe fn run_exemption(env: JNIEnv, prefixes: jobjectArray) -> Result<(), &'static str> {
    let table = (*env).f.as_ptr();
    let find_class: unsafe extern "system" fn(JNIEnv, *const c_char) -> jclass = table_fn(table, slot::FIND_CLASS);
    let class = find_class(env, c"dalvik/system/VMRuntime".as_ptr());
    if class.is_null() {
        return Err("VMRuntime class not found");
    }
    let outcome = call_set_exemptions(env, class, prefixes);
    let delete_local_ref: unsafe extern "system" fn(JNIEnv, jobject) = table_fn(table, slot::DELETE_LOCAL_REF);
    delete_local_ref(env, class);
    outcome
}

/// # Safety
/// `env` must be valid; `class` a live `VMRuntime` class reference.
unsafe fn call_set_exemptions(env: JNIEnv, class: jclass, prefixes: jobjectArray) -> Result<(), &'static str> {
    let table = (*env).f.as_ptr();
    let get_static_method_id: unsafe extern "system" fn(JNIEnv, jclass, *const c_char, *const c_char) -> jmethodID =
        table_fn(table, slot::GET_STATIC_METHOD_ID);
    let get_runtime = get_static_method_id(env, class, c"getRuntime".as_ptr(), c"()Ldalvik/system/VMRuntime;".as_ptr());
    if get_runtime.is_null() {
        return Err("VMRuntime.getRuntime not found");
    }
    let call_static_object: unsafe extern "system" fn(JNIEnv, jclass, jmethodID, *const jvalue) -> jobject =
        table_fn(table, slot::CALL_STATIC_OBJECT_METHOD_A);
    let runtime = call_static_object(env, class, get_runtime, std::ptr::null());
    if runtime.is_null() {
        return Err("VMRuntime.getRuntime returned null");
    }

    let outcome = set_exemptions_on(env, class, runtime, prefixes);
    let delete_local_ref: unsafe extern "system" fn(JNIEnv, jobject) = table_fn(table, slot::DELETE_LOCAL_REF);
    delete_local_ref(env, runtime);
    outcome
}

/// # Safety
/// `env`, `class` and `runtime` must be live; `runtime` an instance of `class`.
unsafe fn set_exemptions_on(env: JNIEnv, class: jclass, runtime: jobject, prefixes: jobjectArray) -> Result<(), &'static str> {
    let table = (*env).f.as_ptr();
    let get_method_id: unsafe extern "system" fn(JNIEnv, jclass, *const c_char, *const c_char) -> jmethodID =
        table_fn(table, slot::GET_METHOD_ID);
    let set_exemptions = get_method_id(env, class, c"setHiddenApiExemptions".as_ptr(), c"([Ljava/lang/String;)V".as_ptr());
    if set_exemptions.is_null() {
        return Err("VMRuntime.setHiddenApiExemptions not found");
    }
    let call_void: unsafe extern "system" fn(JNIEnv, jobject, jmethodID, *const jvalue) =
        table_fn(table, slot::CALL_VOID_METHOD_A);
    let args = [jvalue { l: prefixes }];
    call_void(env, runtime, set_exemptions, args.as_ptr());

    let exception_check: unsafe extern "system" fn(JNIEnv) -> jboolean = table_fn(table, slot::EXCEPTION_CHECK);
    if exception_check(env) == 0 {
        return Ok(());
    }
    let exception_clear: unsafe extern "system" fn(JNIEnv) = table_fn(table, slot::EXCEPTION_CLEAR);
    exception_clear(env);
    Err("setHiddenApiExemptions threw")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bytes::{hex, parse_hex};
    use crate::control::id;
    use std::sync::{Mutex, OnceLock};

    /// Fake VM state, shared because the exemption path runs on a second thread.
    struct Mock {
        calls: Vec<String>,
        /// Buffer returned for every array argument.
        input: Vec<u8>,
        output: Vec<u8>,
        /// NUL-terminated buffer returned for string arguments.
        utf: Vec<u8>,
    }

    fn with_mock<R>(f: impl FnOnce(&mut Mock) -> R) -> R {
        static MOCK: OnceLock<Mutex<Mock>> = OnceLock::new();
        let mutex = MOCK.get_or_init(|| {
            Mutex::new(Mock { calls: Vec::new(), input: Vec::new(), output: Vec::new(), utf: vec![0] })
        });
        let mut guard = mutex.lock().unwrap_or_else(|e| e.into_inner());
        f(&mut guard)
    }

    fn record(call: String) {
        with_mock(|m| m.calls.push(call));
    }

    unsafe fn text(ptr: *const c_char) -> String {
        CStr::from_ptr(ptr).to_string_lossy().into_owned()
    }

    const ARR: jbyteArray = 0x2000 as jbyteArray;
    const STR: jstring = 0x3000 as jstring;
    const FAKE_CLASS: jclass = 0x4001 as jclass;
    const FAKE_RUNTIME: jobject = 0x4002 as jobject;
    const FAKE_METHOD: jmethodID = 0x5001 as jmethodID;
    const PREFIXES: jobjectArray = 0x6001 as jobjectArray;

    unsafe extern "system" fn m_unexpected() {
        record("unexpected".into());
    }

    unsafe extern "system" fn m_get_array_length(_env: JNIEnv, _arr: jbyteArray) -> jsize {
        with_mock(|m| m.input.len() as jsize)
    }

    unsafe extern "system" fn m_get_byte_array_region(
        _env: JNIEnv,
        _arr: jbyteArray,
        start: jsize,
        len: jsize,
        buf: *mut jbyte,
    ) {
        with_mock(|m| {
            let bytes = &m.input[start as usize..start as usize + len as usize];
            std::ptr::copy_nonoverlapping(bytes.as_ptr().cast(), buf, len as usize);
        });
    }

    unsafe extern "system" fn m_new_byte_array(_env: JNIEnv, len: jsize) -> jbyteArray {
        record(format!("newByteArray {len}"));
        ARR
    }

    unsafe extern "system" fn m_set_byte_array_region(
        _env: JNIEnv,
        _arr: jbyteArray,
        _start: jsize,
        len: jsize,
        buf: *const jbyte,
    ) {
        let bytes = std::slice::from_raw_parts(buf.cast::<u8>(), len as usize);
        with_mock(|m| m.output.extend_from_slice(bytes));
    }

    unsafe extern "system" fn m_new_string_utf(_env: JNIEnv, s: *const c_char) -> jstring {
        record(format!("newStringUTF {}", text(s)));
        STR
    }

    unsafe extern "system" fn m_get_string_utf_chars(_env: JNIEnv, _s: jstring, copy: *mut jbyte) -> *const c_char {
        with_mock(|m| {
            if !copy.is_null() {
                *copy = 0;
            }
            m.utf.as_ptr().cast()
        })
    }

    unsafe extern "system" fn m_release_string_utf_chars(_env: JNIEnv, _s: jstring, _p: *const c_char) {
        record("releaseStringUTFChars".into());
    }

    unsafe extern "system" fn m_find_class(_env: JNIEnv, name: *const c_char) -> jclass {
        record(format!("findClass {}", text(name)));
        FAKE_CLASS
    }

    unsafe extern "system" fn m_get_static_method_id(
        _env: JNIEnv,
        class: jclass,
        name: *const c_char,
        sig: *const c_char,
    ) -> jmethodID {
        record(format!("getStaticMethodId {class:p} {} {}", text(name), text(sig)));
        FAKE_METHOD
    }

    unsafe extern "system" fn m_call_static_object_method_a(
        _env: JNIEnv,
        class: jclass,
        method: jmethodID,
        args: *const jvalue,
    ) -> jobject {
        record(format!("callStaticObjectMethodA {class:p} {method:p} args_null={}", args.is_null()));
        FAKE_RUNTIME
    }

    unsafe extern "system" fn m_get_method_id(
        _env: JNIEnv,
        class: jclass,
        name: *const c_char,
        sig: *const c_char,
    ) -> jmethodID {
        record(format!("getMethodId {class:p} {} {}", text(name), text(sig)));
        FAKE_METHOD
    }

    unsafe extern "system" fn m_call_void_method_a(_env: JNIEnv, obj: jobject, method: jmethodID, args: *const jvalue) {
        let arg = if args.is_null() { usize::MAX } else { (*args).l as usize };
        record(format!("callVoidMethodA obj={obj:p} method={method:p} arg={arg:#x}"));
    }

    unsafe extern "system" fn m_delete_local_ref(_env: JNIEnv, obj: jobject) {
        record(format!("deleteLocalRef {obj:p}"));
    }

    unsafe extern "system" fn m_exception_check(_env: JNIEnv) -> jboolean {
        record("exceptionCheck".into());
        0
    }

    unsafe extern "system" fn m_exception_clear(_env: JNIEnv) {
        record("exceptionClear".into());
    }

    unsafe extern "system" fn m_get_java_vm(_env: JNIEnv, out: *mut JavaVM) -> jint {
        *out = mock_vm();
        0
    }

    unsafe extern "system" fn m_attach(_vm: JavaVM, out: *mut JNIEnv, _arg: *mut c_void) -> jint {
        record("attach".into());
        *out = mock_env();
        0
    }

    unsafe extern "system" fn m_detach(_vm: JavaVM) -> jint {
        record("detach".into());
        0
    }

    /// Stores a typed mock in a table slot.
    fn install<T: Copy>(table: &mut [RawFn], idx: usize, func: T) {
        table[idx] = unsafe { std::mem::transmute_copy(&func) };
    }

    fn mock_env() -> JNIEnv {
        static ENV: OnceLock<SendPtr<JNIEnv>> = OnceLock::new();
        ENV.get_or_init(|| SendPtr(build_env())).0
    }

    fn build_env() -> JNIEnv {
            let mut table = Box::new(JniTable { f: [m_unexpected as RawFn; JNI_TABLE_LEN] });
            install(&mut table.f, slot::FIND_CLASS, m_find_class as unsafe extern "system" fn(JNIEnv, *const c_char) -> jclass);
            install(&mut table.f, slot::EXCEPTION_CLEAR, m_exception_clear as unsafe extern "system" fn(JNIEnv));
            install(&mut table.f, slot::DELETE_LOCAL_REF, m_delete_local_ref as unsafe extern "system" fn(JNIEnv, jobject));
            install(
                &mut table.f,
                slot::GET_METHOD_ID,
                m_get_method_id as unsafe extern "system" fn(JNIEnv, jclass, *const c_char, *const c_char) -> jmethodID,
            );
            install(
                &mut table.f,
                slot::CALL_VOID_METHOD_A,
                m_call_void_method_a as unsafe extern "system" fn(JNIEnv, jobject, jmethodID, *const jvalue),
            );
            install(
                &mut table.f,
                slot::GET_STATIC_METHOD_ID,
                m_get_static_method_id as unsafe extern "system" fn(JNIEnv, jclass, *const c_char, *const c_char) -> jmethodID,
            );
            install(
                &mut table.f,
                slot::CALL_STATIC_OBJECT_METHOD_A,
                m_call_static_object_method_a as unsafe extern "system" fn(JNIEnv, jclass, jmethodID, *const jvalue) -> jobject,
            );
            install(&mut table.f, slot::NEW_STRING_UTF, m_new_string_utf as unsafe extern "system" fn(JNIEnv, *const c_char) -> jstring);
            install(
                &mut table.f,
                slot::GET_STRING_UTF_CHARS,
                m_get_string_utf_chars as unsafe extern "system" fn(JNIEnv, jstring, *mut jbyte) -> *const c_char,
            );
            install(
                &mut table.f,
                slot::RELEASE_STRING_UTF_CHARS,
                m_release_string_utf_chars as unsafe extern "system" fn(JNIEnv, jstring, *const c_char),
            );
            install(&mut table.f, slot::GET_ARRAY_LENGTH, m_get_array_length as unsafe extern "system" fn(JNIEnv, jbyteArray) -> jsize);
            install(&mut table.f, slot::NEW_BYTE_ARRAY, m_new_byte_array as unsafe extern "system" fn(JNIEnv, jsize) -> jbyteArray);
            install(
                &mut table.f,
                slot::GET_BYTE_ARRAY_REGION,
                m_get_byte_array_region as unsafe extern "system" fn(JNIEnv, jbyteArray, jsize, jsize, *mut jbyte),
            );
            install(
                &mut table.f,
                slot::SET_BYTE_ARRAY_REGION,
                m_set_byte_array_region as unsafe extern "system" fn(JNIEnv, jbyteArray, jsize, jsize, *const jbyte),
            );
            install(&mut table.f, slot::GET_JAVA_VM, m_get_java_vm as unsafe extern "system" fn(JNIEnv, *mut JavaVM) -> jint);
            install(&mut table.f, slot::EXCEPTION_CHECK, m_exception_check as unsafe extern "system" fn(JNIEnv) -> jboolean);
            Box::into_raw(table)
    }

    fn mock_vm() -> JavaVM {
        static VM: OnceLock<SendPtr<JavaVM>> = OnceLock::new();
        VM.get_or_init(|| {
            let mut table = Box::new(VmTable { f: [m_unexpected as RawFn; VM_TABLE_LEN] });
            install(
                &mut table.f,
                vm_slot::ATTACH_CURRENT_THREAD,
                m_attach as unsafe extern "system" fn(JavaVM, *mut JNIEnv, *mut c_void) -> jint,
            );
            install(&mut table.f, vm_slot::DETACH_CURRENT_THREAD, m_detach as unsafe extern "system" fn(JavaVM) -> jint);
            SendPtr(Box::into_raw(table))
        })
        .0
    }

    /// Serializes the tests: the fake VM state is process-global.
    fn test_lock() -> std::sync::MutexGuard<'static, ()> {
        static LOCK: Mutex<()> = Mutex::new(());
        LOCK.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// Clears the recorder and makes `input` the content of every array argument.
    fn armed(input: Vec<u8>) -> JNIEnv {
        with_mock(|m| {
            m.calls.clear();
            m.output.clear();
            m.input = input;
        });
        mock_env()
    }

    fn take_output() -> Vec<u8> {
        with_mock(|m| std::mem::take(&mut m.output))
    }

    fn calls() -> Vec<String> {
        with_mock(|m| m.calls.clone())
    }

    /// Every table slot the bridge does not mean to use is wired to
    /// `m_unexpected`, so a wrong slot index shows up here.
    fn assert_no_unexpected() {
        let unexpected: Vec<String> = calls().into_iter().filter(|c| c == "unexpected").collect();
        assert!(unexpected.is_empty(), "unexpected JNI calls: {unexpected:?}");
    }

    fn decode_steps(bytes: &[u8]) -> Vec<(u32, Vec<u8>)> {
        let mut out = Vec::new();
        let mut rest = bytes;
        while rest.len() >= 8 {
            let delay = u32::from_le_bytes(rest[0..4].try_into().unwrap());
            let len = u32::from_le_bytes(rest[4..8].try_into().unwrap()) as usize;
            assert!(rest.len() >= 8 + len);
            out.push((delay, rest[8..8 + len].to_vec()));
            rest = &rest[8 + len..];
        }
        assert!(rest.is_empty());
        out
    }

    const HANDSHAKE: &str = "00000400010002000000000000000000";

    #[test]
    fn version_is_returned_as_a_java_string() {
        let _guard = test_lock();
        {
            let env = armed(Vec::new());
            let s = Java_com_podbridge_app_core_NativeKt_nativeVersion(env, std::ptr::null_mut());
            assert_eq!(s, STR);
        }
        assert_eq!(calls(), vec![format!("newStringUTF {}", crate::VERSION)]);
    }

    #[test]
    fn session_roundtrip_through_the_bridge() {
        let _guard = test_lock();
        {
            let env = armed(Vec::new());
            let handle = Java_com_podbridge_app_core_NativeKt_nativeCreateSession(env, std::ptr::null_mut());
            assert_ne!(handle, 0);
            let null = std::ptr::null_mut();

            // Startup: thirteen steps, the handshake first with no delay.
            Java_com_podbridge_app_core_NativeKt_nativeStartupSteps(env, null, handle);
            let steps = decode_steps(&take_output());
            assert_eq!(steps.len(), 13);
            assert_eq!(hex(&steps[0].1), HANDSHAKE);
            assert_eq!(steps[0].0, 0);

            // A battery packet comes in.
            let env = armed(parse_hex("04 00 04 00 04 00 01 04 01 55 02 01").unwrap());
            Java_com_podbridge_app_core_NativeKt_nativeIngest(env, null, handle, ARR);
            let events = String::from_utf8(take_output()).unwrap();
            assert!(events.starts_with(r#"[{"type":"battery","battery":{"single":null,"left":{"component":"left","level":85"#), "{events}");

            // Settings go out and are mirrored in the state document.
            let env = armed(Vec::new());
            Java_com_podbridge_app_core_NativeKt_nativeApplyControl(env, null, handle, id::LISTENING_MODE.into(), 2, 0, 0, 0);
            assert_eq!(hex(&take_output()), "0400040009000D02000000");
            Java_com_podbridge_app_core_NativeKt_nativeRequest(env, null, handle, Request::ClaimOwnership as jint);
            assert_eq!(hex(&take_output()), "0400040009000601000000");
            Java_com_podbridge_app_core_NativeKt_nativeRequest(env, null, handle, 99);
            assert!(take_output().is_empty());

            Java_com_podbridge_app_core_NativeKt_nativeState(env, null, handle);
            let state = String::from_utf8(take_output()).unwrap();
            assert!(state.contains(r#""listeningMode":"anc""#), "{state}");
            assert!(state.contains(r#""ownsConnection":true"#), "{state}");

            // Keys are requested separately and never appear in the state document.
            Java_com_podbridge_app_core_NativeKt_nativeKeys(env, null, handle);
            assert_eq!(String::from_utf8(take_output()).unwrap(), r#"{"irk":null,"encKey":null}"#);
            let mut magic_keys = vec![0x04u8, 0x00, 0x04, 0x00, 0x31, 0x00, 0x02];
            magic_keys.extend_from_slice(&[0x01, 0x00, 0x02, 0x00, 0xAA, 0xBB, 0x04, 0x00, 0x02, 0x00, 0xCC, 0xDD]);
            let env = armed(magic_keys);
            Java_com_podbridge_app_core_NativeKt_nativeIngest(env, null, handle, ARR);
            take_output();
            Java_com_podbridge_app_core_NativeKt_nativeKeys(env, null, handle);
            assert_eq!(String::from_utf8(take_output()).unwrap(), format!("{{\"irk\":\"AABB\",\"encKey\":\"CCDD\"}}"));
            Java_com_podbridge_app_core_NativeKt_nativeState(env, null, handle);
            let state = String::from_utf8(take_output()).unwrap();
            assert!(!state.contains("AABB") && !state.contains("CCDD"), "keys must stay out of the state document");

            Java_com_podbridge_app_core_NativeKt_nativePacketLog(env, null, handle, 3);
            let log = String::from_utf8(take_output()).unwrap();
            assert!(log.starts_with("[{") && log.contains(r#""dir":"out""#), "{log}");

            Java_com_podbridge_app_core_NativeKt_nativeSetEq(env, null, handle, 1, 250, -5, 60);
            assert_eq!(hex(&take_output()), "0400040063000500010264003C");

            Java_com_podbridge_app_core_NativeKt_nativeRename(env, null, handle, std::ptr::null_mut());
            assert!(take_output().is_empty());
            with_mock(|m| m.utf = b"Pods\0".to_vec());
            Java_com_podbridge_app_core_NativeKt_nativeRename(env, null, handle, STR);
            assert_eq!(hex(&take_output()), "040004001A00010400506F6473");

            Java_com_podbridge_app_core_NativeKt_nativeSetClaimOwnership(env, null, handle, 0);
            Java_com_podbridge_app_core_NativeKt_nativeStartupSteps(env, null, handle);
            assert_eq!(decode_steps(&take_output()).len(), 12);

            Java_com_podbridge_app_core_NativeKt_nativeDisconnected(env, null, handle);
            Java_com_podbridge_app_core_NativeKt_nativeState(env, null, handle);
            assert!(String::from_utf8(take_output()).unwrap().contains(r#""listeningMode":null"#));

            Java_com_podbridge_app_core_NativeKt_nativeDestroySession(env, null, handle);
            Java_com_podbridge_app_core_NativeKt_nativeDestroySession(env, null, 0);
        }
        assert_no_unexpected();
    }

    #[test]
    fn tone_takes_eight_little_endian_floats() {
        let _guard = test_lock();
        {
            let env = armed(Vec::new());
            let handle = Java_com_podbridge_app_core_NativeKt_nativeCreateSession(env, std::ptr::null_mut());
            let null = std::ptr::null_mut();

            let mut eq = Vec::new();
            for gain in [0.0f32, 10.0, 20.0, 30.0, 40.0, 50.0, 60.0, 70.0] {
                eq.extend_from_slice(&gain.to_le_bytes());
            }
            let env = armed(eq);
            Java_com_podbridge_app_core_NativeKt_nativeSetTone(env, null, handle, 1, 0, ARR);
            let out = take_output();
            assert_eq!(out.len(), 140);
            assert_eq!(hex(&out[..12]), "040004005300840002020100");

            // A buffer of the wrong size is rejected without touching the session.
            armed(vec![0; 31]);
            Java_com_podbridge_app_core_NativeKt_nativeSetTone(env, null, handle, 1, 0, ARR);
            assert!(take_output().is_empty());

            Java_com_podbridge_app_core_NativeKt_nativeDestroySession(env, null, handle);
        }
        assert_no_unexpected();
    }

    #[test]
    fn null_handle_and_null_arguments_are_tolerated() {
        let _guard = test_lock();
        {
            let null = std::ptr::null_mut();
            let env = armed(parse_hex("04 00 04 00 06 00 00 00").unwrap());
            Java_com_podbridge_app_core_NativeKt_nativeIngest(env, null, 0, ARR);
            assert_eq!(take_output(), b"[]");

            Java_com_podbridge_app_core_NativeKt_nativeState(env, null, 0);
            assert!(take_output().is_empty());
            Java_com_podbridge_app_core_NativeKt_nativeApplyControl(env, null, 0, 13, 2, 0, 0, 0);
            assert!(take_output().is_empty());
            Java_com_podbridge_app_core_NativeKt_nativeStartupSteps(env, null, 0);
            assert!(take_output().is_empty());
            Java_com_podbridge_app_core_NativeKt_nativeDisconnected(env, null, 0);
            Java_com_podbridge_app_core_NativeKt_nativeSetClaimOwnership(env, null, 0, 1);

            let env = armed(Vec::new());
            let handle = Java_com_podbridge_app_core_NativeKt_nativeCreateSession(env, null);
            Java_com_podbridge_app_core_NativeKt_nativeIngest(env, null, handle, null);
            assert_eq!(take_output(), b"[]");
            Java_com_podbridge_app_core_NativeKt_nativeStartupSteps(env, null, handle);
            assert_eq!(decode_steps(&take_output()).len(), 13);
            Java_com_podbridge_app_core_NativeKt_nativeDestroySession(env, null, handle);
        }
        assert_no_unexpected();
    }

    /// 27-byte advertisement whose encrypted block carries left 78 %
    /// (charging), right 64 %, case 41 % (charging).
    fn advertisement(key: &[u8; 16]) -> Vec<u8> {
        let mut plain = [0u8; 16];
        plain[1] = 0x80 | 78;
        plain[2] = 64;
        plain[3] = 0x80 | 41;
        crate::aes::Aes::new(key).unwrap().encrypt_block(&mut plain);
        let mut adv = vec![0x07, 0x19, 1, 0x24, 0x20, 0x20, 0x00, 0x00, 0x0F, 0x00, 0x05];
        adv.extend_from_slice(&plain);
        adv
    }

    fn address_resolving_to(irk: &[u8; 16]) -> [u8; 6] {
        let prand_le = [0x35u8, 0x12, 0x7A];
        let hash_le = crate::aes::ah(irk, &prand_le);
        [prand_le[2], prand_le[1], prand_le[0], hash_le[2], hash_le[1], hash_le[0]]
    }

    #[test]
    fn proximity_trusts_the_key_only_after_address_resolution() {
        let _guard = test_lock();
        let key = [0x11u8; 16];
        let irk: [u8; 16] = core::array::from_fn(|i| i as u8);
        let adv = advertisement(&key);
        let doc = |key: Option<&[u8]>, irk: Option<&[u8]>, rpa: Option<&[u8]>| {
            String::from_utf8(crate::proximity::analyze(Some(&adv), key, irk, rpa)).unwrap()
        };

        // Address resolves: exact levels are decrypted.
        let rpa = address_resolving_to(&irk);
        let full = doc(Some(&key), Some(&irk), Some(&rpa));
        assert!(full.starts_with(r#"{"ok":true,"addressVerified":true,"ad":{"paired":true,"modelId":9248"#), "{full}");
        assert!(full.contains(r#""left":{"level":78,"charging":true}"#));
        assert!(full.contains(r#""precise":true"#));

        // Another device's address: coarse levels, key ignored.
        let foreign = [0xAAu8, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF];
        let text = doc(Some(&key), Some(&irk), Some(&foreign));
        assert!(text.contains(r#""addressVerified":false"#));
        assert!(text.contains(r#""precise":false"#), "{text}");

        // No address to check: nothing is verified, so nothing is decrypted.
        let text = doc(Some(&key), Some(&irk), None);
        assert!(text.contains(r#""addressVerified":null,"ad""#));
        assert!(text.contains(r#""precise":false"#), "{text}");
        let text = doc(None, None, None);
        assert!(text.contains(r#""addressVerified":null"#));

        // A malformed key only matters once it would be used.
        assert!(doc(Some(&[1u8; 10]), Some(&irk), Some(&rpa)).contains("proximity key must be 16, 24 or 32 bytes"));
        assert!(doc(Some(&[1u8; 10]), Some(&irk), Some(&foreign)).contains(r#""ok":true"#));
    }

    #[test]
    fn proximity_reports_errors_as_documents() {
        let _guard = test_lock();
        let doc = |adv: Option<&[u8]>| String::from_utf8(crate::proximity::analyze(adv, None, None, None)).unwrap();
        assert_eq!(doc(None), r#"{"ok":false,"error":"advertisement is null"}"#);
        assert!(doc(Some(&[0x07, 0x19])).contains(r#""error":"advertisement too short: needed 21 bytes, only 2 available"#));
        assert!(doc(Some(&[0x10; 27])).contains(r#""error":"not a proximity message""#));
    }

    #[test]
    fn proximity_through_jni_passes_the_buffer_through() {
        let _guard = test_lock();
        {
            let null = std::ptr::null_mut();
            // Every array argument reads the same buffer, so the address
            // (27 bytes) can never resolve: coarse levels only.
            let env = armed(advertisement(&[0x11u8; 16]));
            Java_com_podbridge_app_core_NativeKt_nativeProximity(env, null, ARR, ARR, ARR, ARR);
            let text = String::from_utf8(take_output()).unwrap();
            assert!(text.contains(r#""ok":true,"addressVerified":null"#), "{text}");
            assert!(text.contains(r#""precise":false"#), "{text}");

            let env = armed(vec![0x10; 27]);
            Java_com_podbridge_app_core_NativeKt_nativeProximity(env, null, ARR, null, null, null);
            assert!(String::from_utf8(take_output()).unwrap().contains("not a proximity message"));

            let env = armed(Vec::new());
            Java_com_podbridge_app_core_NativeKt_nativeProximity(env, null, null, null, null, null);
            assert!(String::from_utf8(take_output()).unwrap().contains("advertisement is null"));
        }
        assert_no_unexpected();
    }

    #[test]
    fn hidden_api_exemption_runs_the_documented_sequence() {
        let _guard = test_lock();
        {
            let null = std::ptr::null_mut();
            let env = armed(Vec::new());
            let ok = Java_com_podbridge_app_core_NativeKt_nativeSetHiddenApiExemptions(env, null, PREFIXES);
            assert_eq!(ok, 1);
            assert_eq!(
                calls(),
                vec![
                    "attach".to_string(),
                    "findClass dalvik/system/VMRuntime".to_string(),
                    "getStaticMethodId 0x4001 getRuntime ()Ldalvik/system/VMRuntime;".to_string(),
                    "callStaticObjectMethodA 0x4001 0x5001 args_null=true".to_string(),
                    "getMethodId 0x4001 setHiddenApiExemptions ([Ljava/lang/String;)V".to_string(),
                    "callVoidMethodA obj=0x4002 method=0x5001 arg=0x6001".to_string(),
                    "exceptionCheck".to_string(),
                    "deleteLocalRef 0x4002".to_string(),
                    "deleteLocalRef 0x4001".to_string(),
                    "detach".to_string(),
                ]
            );

            // A missing array is refused before anything touches the VM.
            let ok = Java_com_podbridge_app_core_NativeKt_nativeSetHiddenApiExemptions(env, null, null);
            assert_eq!(ok, 0);
        }
        assert_no_unexpected();
    }
}
