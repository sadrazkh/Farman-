//! Runs many 16 kHz mono 16-bit WAVs through live sessions and prints one line of JSON for each.
//!
//!     cargo run --release --example bench -- MODEL.tzf VAD.onnx LIST.txt [options] > OUT.jsonl
//!       LIST: one file a line, optionally followed by a tab and the second at which to finish early, as the app does
//!       --context FILE    words to expect, as the app sends them
//!       --phrases FILE    phrases to expect, one a line (tinyasr picks no words of its own from them)
//!       --score X         weight of the context (0: tinyasr's default)
//!       --beam N          0: tinyasr's default
//!       --max-pause S     silence that ends the turn (0: tinyasr's default)
//!       --low-cpu         tinyasr's setting for slow devices
//!       --jobs N          files at a time (default 8)
//!       --fast            only the last pass of each file: near enough to the real thing to compare settings
//!       --trace           every change of the text and every 0.1 s of silence, for trying end-of-speech rules
//!       --times           with --trace: also the second at which each word shown begins
//!
//! The same input gives the same output however busy the computer is: tinyasr spaces its passes by the time they take,
//! and is told they take a tenth of the audio's length, as on a middling phone.

use std::cell::Cell;
use std::fmt::Write;
use std::rc::Rc;
use std::sync::Mutex;
use std::sync::atomic::{AtomicUsize, Ordering};

use tinyasr::{Event, Models, Options, Session, Word};

const FRAME: usize = 640;

#[derive(Default)]
struct Settings {
    context: String,
    phrases: Vec<String>,
    score: f32,
    beam: usize,
    max_pause: f32,
    low_cpu: bool,
    fast: bool,
    trace: bool,
    times: bool,
}

fn main() -> Result<(), String> {
    let mut args = std::env::args().skip(1);
    let (mut files, mut set, mut jobs) = (Vec::new(), Settings::default(), 8usize);
    let read = |p: String| std::fs::read_to_string(&p).map_err(|e| format!("{p}: {e}"));
    while let Some(a) = args.next() {
        let mut value = || args.next().ok_or(format!("{a}: value missing"));
        let bad = |e: &dyn std::fmt::Display| format!("{a}: {e}");
        match a.as_str() {
            "--context" => set.context = read(value()?)?,
            "--phrases" => set.phrases = read(value()?)?.lines().map(String::from).collect(),
            "--score" => set.score = value()?.parse().map_err(|e| bad(&e))?,
            "--beam" => set.beam = value()?.parse().map_err(|e| bad(&e))?,
            "--max-pause" => set.max_pause = value()?.parse().map_err(|e| bad(&e))?,
            "--jobs" => jobs = value()?.parse().map_err(|e| bad(&e))?,
            "--low-cpu" => set.low_cpu = true,
            "--fast" => set.fast = true,
            "--trace" => set.trace = true,
            "--times" => set.times = true,
            _ => files.push(a),
        }
    }
    let [model, vad, list] = files.as_slice() else {
        return Err("usage: bench MODEL.tzf VAD.onnx LIST.txt [options]".into());
    };
    let models = Models::load_file(model, vad)?;
    let list = read(list.clone())?;
    let list: Vec<&str> = list.lines().filter(|l| !l.is_empty()).collect();
    let (next, out) = (AtomicUsize::new(0), Mutex::new(vec![String::new(); list.len()]));
    std::thread::scope(|s| {
        for _ in 0..jobs.max(1) {
            s.spawn(|| {
                while let Some(line) = list.get(next.fetch_add(1, Ordering::Relaxed)) {
                    let i = list.iter().position(|l| std::ptr::eq(*l, *line)).unwrap_or(0);
                    let r = one(&models, line, &set).unwrap_or_else(|e| format!("{{\"error\":{e:?}}}"));
                    out.lock().unwrap()[i] = r;
                }
            });
        }
    });
    println!("{}", out.into_inner().unwrap().join("\n"));
    Ok(())
}

fn one(models: &Models, line: &str, set: &Settings) -> Result<String, String> {
    let (file, stop) = line.split_once('\t').unwrap_or((line, ""));
    let stop: f64 = if stop.is_empty() { f64::INFINITY } else { stop.parse().map_err(|e| format!("{line}: {e}"))? };
    let pcm: Vec<f32> = wav(file)?.iter().map(|&v| v as f32 / 32768.0).collect();

    // the clock: a frame reads it twice around the streaming pass, then twice around a re-decode if it makes one
    let (reads, time, heard) = (Rc::new(Cell::new(0)), Rc::new(Cell::new(0.0)), Rc::new(Cell::new(0.0)));
    let clock = {
        let (reads, time, heard, fast) = (reads.clone(), time.clone(), heard.clone(), set.fast);
        move || {
            reads.set(reads.get() + 1);
            if fast {
                time.set(time.get() + 1000.0); // too slow a computer for anything but the pass it cannot do without
            } else if reads.get() == 4 {
                time.set(time.get() + 0.1 * heard.get());
            }
            time.get()
        }
    };
    let beam = if set.beam == 0 { Options::default().beam } else { set.beam };
    let opt = Options { clock: Some(Box::new(clock)), beam, low_cpu: set.low_cpu, max_pause: set.max_pause, ..Options::default() };
    let mut s = Session::new(models, "fa", opt)?;
    if set.phrases.is_empty() {
        s.set_context(&[(&set.context, 2.0)], set.score);
    } else {
        s.set_context_phrases(&set.phrases.iter().map(String::as_str).collect::<Vec<_>>(), set.score);
    }

    let (mut said_at, mut open_at) = (Vec::new(), Vec::new());
    let (mut said, mut open, mut shown, mut trace, mut end, mut at) = (String::new(), String::new(), String::new(), String::new(), None, 0.0);
    for (i, frame) in pcm.chunks(FRAME).enumerate() {
        at = ((i + 1) * FRAME) as f64 / 16000.0;
        reads.set(0);
        heard.set(at);
        let mut committed = false;
        for e in s.push(frame) {
            match e {
                Event::Commit(w) => {
                    said.push_str(&text(&w));
                    said_at.extend(starts(&w));
                    committed = true;
                }
                Event::Partial { open: o, tail } => {
                    open = text(&o) + &text(&tail);
                    open_at = [starts(&o), starts(&tail)].concat();
                }
                _ => {}
            }
        }
        let now = format!("{said}{open}");
        if set.trace && (now != shown || (s.quiet() > 0.0 && i % 3 == 0)) {
            let _ = write!(trace, "{}[{at:.2},{:.2},{}", if trace.is_empty() { "" } else { "," }, s.quiet(), quoted(&now));
            if set.times {
                let _ = write!(trace, ",{:.2?}", [&said_at[..], &open_at[..]].concat());
            }
            trace.push(']');
            shown = now;
        }
        if committed && open.is_empty() {
            end = Some(at);
            break;
        }
        if at >= stop {
            break;
        }
    }
    let ended = end.is_some();
    if !ended {
        reads.set(2);
        for e in s.finish() {
            if let Event::Commit(w) = e {
                said.push_str(&text(&w));
            }
        }
    }
    let name = file.rsplit(['/', '\\']).next().unwrap_or(file).trim_end_matches(".wav");
    Ok(format!("{{\"id\":{},\"text\":{},\"end\":{at:.2},\"ended\":{ended},\"trace\":[{trace}]}}", quoted(name), quoted(&said)))
}

fn quoted(s: &str) -> String {
    format!("\"{}\"", s.trim().replace('\\', "\\\\").replace('"', "\\\""))
}

fn text(ws: &[Word]) -> String {
    ws.iter().map(|w| if w.join { w.text.clone() } else { format!(" {}", w.text) }).collect()
}

/// When each word of [`text`] begins.
fn starts(ws: &[Word]) -> Vec<f32> {
    ws.iter().filter(|w| !w.join).map(|w| w.start).collect()
}

/// The samples of a WAV with a plain 44-byte header.
fn wav(path: &str) -> Result<Vec<i16>, String> {
    let b = std::fs::read(path).map_err(|e| format!("{path}: {e}"))?;
    if b.get(20..28) != Some(&[1, 0, 1, 0, 0x80, 0x3e, 0, 0]) || b.get(36..40) != Some(b"data") {
        return Err(format!("{path}: not a plain 16 kHz mono 16-bit WAV"));
    }
    Ok(b[44..].chunks_exact(2).map(|x| i16::from_le_bytes([x[0], x[1]])).collect())
}
