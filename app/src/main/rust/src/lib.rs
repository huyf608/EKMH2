use jni::objects::{JClass, JString};
use jni::sys::jlong;
use jni::JNIEnv;
use std::fs::File;
use std::io;
use std::path::Path;

/// Java: com.ekmhckq.app.RustZstd.decompressFile(String src, String dst) -> long
/// 返回解压字节数；负数为错误码。
fn decompress(src: &str, dst: &str) -> io::Result<u64> {
    let f = File::open(Path::new(src))?;
    let mut dec = zstd::stream::read::Decoder::new(f)?;
    let mut out = File::create(Path::new(dst))?;
    io::copy(&mut dec, &mut out)
}

#[no_mangle]
pub extern "system" fn Java_com_ekmhckq_app_RustZstd_decompressFile<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    src: JString<'local>,
    dst: JString<'local>,
) -> jlong {
    let src: String = match env.get_string(&src) {
        Ok(s) => s.into(),
        Err(_) => return -1,
    };
    let dst: String = match env.get_string(&dst) {
        Ok(s) => s.into(),
        Err(_) => return -2,
    };
    match decompress(&src, &dst) {
        Ok(n) => n as jlong,
        Err(_) => -3,
    }
}
