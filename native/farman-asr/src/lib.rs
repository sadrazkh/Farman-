//! What Farman needs of tinyasr: load the models, run live sessions, report events as JSON.
//!
//! [`engine`] is plain Rust and also runs on a desktop (see `examples/transcribe.rs`); `jni_api` is the Android side.

pub mod engine;
mod json;

#[cfg(target_os = "android")]
mod cpu;
#[cfg(target_os = "android")]
mod jni_api;
