//! Link settings of the Android library.
fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    let var = |name: &str| std::env::var(name).unwrap_or_default();
    if var("CARGO_CFG_TARGET_OS") != "android" {
        return;
    }
    println!("cargo:rustc-link-arg-cdylib=-Wl,-soname,libfarman_asr.so");
    if var("CARGO_CFG_TARGET_POINTER_WIDTH") == "64" {
        // devices with 16 KB memory pages refuse libraries aligned to 4 KB
        println!("cargo:rustc-link-arg-cdylib=-Wl,-z,max-page-size=16384");
        println!("cargo:rustc-link-arg-cdylib=-Wl,-z,common-page-size=16384");
    }
}
