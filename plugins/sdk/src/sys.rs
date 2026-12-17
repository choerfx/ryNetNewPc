macro_rules! imports {
    ($( $(#[$m:meta])* fn $name:ident($($a:ident: $t:ty),* $(,)?) $(-> $r:ty)?; )*) => {
        #[cfg(target_arch = "wasm32")]
        #[link(wasm_import_module = "rynet")]
        unsafe extern "C" {
            $( $(#[$m])* pub fn $name($($a: $t),*) $(-> $r)?; )*
        }

        #[cfg(not(target_arch = "wasm32"))]
        mod native {
            $(
                #[allow(unused_variables, clippy::missing_safety_doc)]
                pub unsafe fn $name($($a: $t),*) $(-> $r)? {
                    panic!(concat!("rynet host function `", stringify!($name), "` exists only inside the app"))
                }
            )*
        }
        #[cfg(not(target_arch = "wasm32"))]
        pub use native::*;
    };
}

imports! {
    fn log(level: u32, ptr: *const u8, len: usize);
    fn routes(ptr: *const u8, len: usize) -> i32;
    fn now_ms() -> i64;
    fn unix_ms() -> i64;
    fn random(ptr: *mut u8, len: usize) -> i32;
    fn last_error(ptr: *mut u8, cap: usize) -> i32;
    fn set_error(ptr: *const u8, len: usize) -> i32;
    fn settings(ptr: *mut u8, cap: usize) -> i32;
    fn arg(ptr: *mut u8, cap: usize) -> i32;
    fn ret(ptr: *const u8, len: usize) -> i32;
    fn timer(ms: u32) -> i32;
    fn open(kind: u32, ptr: *const u8, len: usize) -> i32;
    fn status(h: u32) -> i32;
    fn info(h: u32, ptr: *mut u8, cap: usize) -> i32;
    fn target(h: u32, ptr: *mut u8, cap: usize) -> i32;
    fn read(h: u32, ptr: *mut u8, cap: usize) -> i32;
    fn write(h: u32, ptr: *const u8, len: usize) -> i32;
    fn recv(h: u32, ptr: *mut u8, cap: usize) -> i32;
    fn send(h: u32, ptr: *const u8, len: usize) -> i32;
    fn shutdown(h: u32) -> i32;
    fn close(h: u32) -> i32;
    fn accept(h: u32) -> i32;
    fn reject(h: u32, ptr: *const u8, len: usize) -> i32;
    fn splice(conn: u32, stream: u32) -> i32;
    fn export_keying(h: u32, label: *const u8, label_len: usize, ctx: *const u8, ctx_len: usize, out: *mut u8, out_len: usize) -> i32;
    fn hash(alg: u32, ptr: *const u8, len: usize, out: *mut u8, cap: usize) -> i32;
    fn mac(alg: u32, key: *const u8, key_len: usize, ptr: *const u8, len: usize, out: *mut u8, cap: usize) -> i32;
    fn hkdf(alg: u32, salt: *const u8, salt_len: usize, ikm: *const u8, ikm_len: usize, info: *const u8, info_len: usize, out: *mut u8, out_len: usize) -> i32;
    fn seal(alg: u32, key: *const u8, key_len: usize, nonce: *const u8, nonce_len: usize, aad: *const u8, aad_len: usize, buf: *mut u8, len: usize, cap: usize) -> i32;
    fn unseal(alg: u32, key: *const u8, key_len: usize, nonce: *const u8, nonce_len: usize, aad: *const u8, aad_len: usize, buf: *mut u8, len: usize) -> i32;
    fn cipher(alg: u32, key: *const u8, key_len: usize, iv: *const u8, iv_len: usize, buf: *mut u8, len: usize) -> i32;
    fn x25519(scalar: *const u8, point: *const u8, point_len: usize, out: *mut u8) -> i32;
    fn verify(alg: u32, key: *const u8, key_len: usize, msg: *const u8, msg_len: usize, sig: *const u8, sig_len: usize) -> i32;
    fn kv_get(key: *const u8, key_len: usize, out: *mut u8, cap: usize) -> i32;
    fn kv_set(key: *const u8, key_len: usize, val: *const u8, val_len: usize) -> i32;
}
