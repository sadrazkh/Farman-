//! Models and sessions behind number handles. A handle is never reused, so a stale, zero or already freed one is an
//! error or a no-op and never touches memory.

use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, LazyLock, Mutex, MutexGuard};

use tinyasr::{Models, Options, Session};

use crate::json;

struct Live {
    // declared before `_models`: dropped first
    session: Session<'static>,
    _models: Arc<Models>,
}

// SAFETY: the only part of a `Session` that is not `Send` is `Options::clock`, which is always `None` here.
unsafe impl Send for Live {}

static NEXT: AtomicI64 = AtomicI64::new(1);
static MODELS: LazyLock<Mutex<HashMap<i64, Arc<Models>>>> = LazyLock::new(Default::default);
static SESSIONS: LazyLock<Mutex<HashMap<i64, Arc<Mutex<Live>>>>> = LazyLock::new(Default::default);

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

fn handle() -> i64 {
    NEXT.fetch_add(1, Ordering::Relaxed)
}

/// Loads the unpacked model files. `threads`: how many run the bigger steps (0 and 1: only the calling thread).
pub fn load(asr: &str, vad: &str, threads: usize) -> Result<i64, String> {
    let mut m = Models::load_file(asr, vad)?;
    m.set_threads(threads);
    let h = handle();
    lock(&MODELS).insert(h, Arc::new(m));
    Ok(h)
}

/// The memory goes once the last session of these models is closed too.
pub fn free(models: i64) {
    let gone = lock(&MODELS).remove(&models);
    drop(gone);
}

/// `phrases`: made likelier, one a line; tinyasr takes the first 64 and leaves out those that are a single common word
/// to it. `score`: by how much, for each piece of a word; 0 for tinyasr's own weight. `max_pause`: seconds of silence after which everything is committed; 0 for tinyasr's own limit.
pub fn open(models: i64, lang: &str, phrases: &str, score: f32, low_cpu: bool, max_pause: f32) -> Result<i64, String> {
    let m = lock(&MODELS).get(&models).cloned().ok_or("the models are not loaded")?;
    // SAFETY: `Live` keeps the Arc for as long as the session, and an Arc's content does not move.
    let lent: &'static Models = unsafe { &*Arc::as_ptr(&m) };
    let mut session = Session::new(lent, lang, Options { low_cpu, max_pause, ..Options::default() })?;
    session.set_context_phrases(&phrases.lines().collect::<Vec<_>>(), score);
    let h = handle();
    lock(&SESSIONS).insert(h, Arc::new(Mutex::new(Live { session, _models: m })));
    Ok(h)
}

fn with_session<R>(session: i64, f: impl FnOnce(&mut Session<'static>) -> R) -> Result<R, String> {
    let s = lock(&SESSIONS).get(&session).cloned().ok_or("the session is closed")?;
    // poisoned: an earlier call panicked half way, its state cannot be trusted
    let mut s = s.lock().map_err(|_| "the session failed earlier")?;
    Ok(f(&mut s.session))
}

/// 16 kHz mono samples in, a JSON array of events out.
pub fn push(session: i64, pcm: &[i16]) -> Result<String, String> {
    let x: Vec<f32> = pcm.iter().map(|&v| v as f32 / 32768.0).collect();
    with_session(session, |s| json::events(&s.push(&x)))
}

/// Seconds since the last speech heard; 0 while someone speaks.
pub fn quiet(session: i64) -> Result<f32, String> {
    with_session(session, |s| s.quiet())
}

/// End of audio: everything still open becomes final.
pub fn finish(session: i64) -> Result<String, String> {
    with_session(session, |s| json::events(&s.finish()))
}

pub fn close(session: i64) {
    let gone = lock(&SESSIONS).remove(&session);
    drop(gone);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stale_handles_are_errors_or_no_ops() {
        for h in [0, -1, i64::MAX] {
            free(h);
            close(h);
            assert!(open(h, "fa", "", 0.0, false, 0.0).is_err());
            assert!(push(h, &[0; 160]).is_err());
            assert!(quiet(h).is_err());
            assert!(finish(h).is_err());
        }
    }

    #[test]
    fn missing_files_are_an_error() {
        assert!(load("no-such-file.tzf", "no-such-file.onnx", 1).is_err());
    }
}
