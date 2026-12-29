//! The native methods of `app.farman.speech.NativeAsr`. A failure becomes a Java IllegalStateException; a panic is
//! caught and becomes one too, so it never crosses into the VM.

use std::panic::{AssertUnwindSafe, catch_unwind};

use jni::JNIEnv;
use jni::objects::{JClass, JShortArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};

use crate::{cpu, engine};

fn guard<'l, R>(env: &mut JNIEnv<'l>, failed: R, body: impl FnOnce(&mut JNIEnv<'l>) -> Result<R, String>) -> R {
    let message = match catch_unwind(AssertUnwindSafe(|| body(env))) {
        Ok(Ok(r)) => return r,
        Ok(Err(e)) => e,
        Err(_) => "internal error in the speech library".into(),
    };
    // a JNI call that failed may have left its own exception, which is as good
    if !env.exception_check().unwrap_or(true) {
        let _ = env.throw_new("java/lang/IllegalStateException", message);
    }
    failed
}

fn text(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    if s.is_null() {
        return Ok(String::new());
    }
    Ok(env.get_string(s).map_err(|e| e.to_string())?.into())
}

fn string(env: &mut JNIEnv, s: String) -> Result<jstring, String> {
    Ok(env.new_string(s).map_err(|e| e.to_string())?.into_raw())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_pinToBigCores<'l>(mut env: JNIEnv<'l>, _: JClass<'l>) -> jint {
    guard(&mut env, 1, |_| Ok(cpu::pin_to_big_cores() as jint))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_load<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    asr: JString<'l>,
    vad: JString<'l>,
    threads: jint,
) -> jlong {
    guard(&mut env, 0, |env| {
        let (asr, vad) = (text(env, &asr)?, text(env, &vad)?);
        engine::load(&asr, &vad, threads.max(1) as usize)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_free<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, models: jlong) {
    guard(&mut env, (), |_| {
        engine::free(models);
        Ok(())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_open<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    models: jlong,
    language: JString<'l>,
    phrases: JString<'l>,
    score: jfloat,
    low_cpu: jboolean,
    max_pause: jfloat,
) -> jlong {
    guard(&mut env, 0, |env| {
        let (language, phrases) = (text(env, &language)?, text(env, &phrases)?);
        engine::open(models, &language, &phrases, score, low_cpu != 0, max_pause)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_push<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    session: jlong,
    pcm: JShortArray<'l>,
    count: jint,
) -> jstring {
    guard(&mut env, std::ptr::null_mut(), |env| {
        if pcm.is_null() || count < 0 || count > env.get_array_length(&pcm).map_err(|e| e.to_string())? {
            return Err("bad audio buffer".into());
        }
        let mut samples = vec![0i16; count as usize];
        env.get_short_array_region(&pcm, 0, &mut samples).map_err(|e| e.to_string())?;
        let events = engine::push(session, &samples)?;
        string(env, events)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_quiet<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, session: jlong) -> jfloat {
    guard(&mut env, 0.0, |_| engine::quiet(session))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_finish<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, session: jlong) -> jstring {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let events = engine::finish(session)?;
        string(env, events)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_farman_speech_NativeAsr_close<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, session: jlong) {
    guard(&mut env, (), |_| {
        engine::close(session);
        Ok(())
    })
}
