//! Transcribes 16 kHz mono 16-bit WAVs on the desktop the way the app does: 100 ms at a time, until the end of turn.
//!
//!     cargo run --release --example transcribe -- MODEL.tzf VAD.onnx [options] A.wav B.wav ...
//!       --phrases TEXT    phrases to expect, separated by | (as the app sends its hints)
//!       --score X         their weight (0: tinyasr's default; the app: 2)
//!       --threads N       default 1
//!       --low-cpu         tinyasr's setting for slow devices
//!       --tail SECONDS    silence added after each file (default 2)
//!       --events          print the events as well
//!
//! Prints: file, transcript, second of audio at which the turn ended ("end": at the end of the audio), speed as a
//! multiple of real time, longest time one 100 ms step took.

use std::time::Instant;

use farman_asr::engine;

fn main() -> Result<(), String> {
    let mut args = std::env::args().skip(1);
    let (mut files, mut phrases, mut score, mut threads, mut low_cpu, mut tail, mut show) =
        (Vec::new(), String::new(), 0.0f32, 1usize, false, 2.0f32, false);
    while let Some(a) = args.next() {
        let mut value = || args.next().ok_or(format!("{a}: value missing"));
        match a.as_str() {
            "--phrases" => phrases = value()?.replace('|', "\n"),
            "--score" => score = value()?.parse().map_err(|e| format!("{e}"))?,
            "--threads" => threads = value()?.parse().map_err(|e| format!("{e}"))?,
            "--tail" => tail = value()?.parse().map_err(|e| format!("{e}"))?,
            "--low-cpu" => low_cpu = true,
            "--events" => show = true,
            _ => files.push(a),
        }
    }
    if files.len() < 3 {
        return Err("usage: transcribe MODEL.tzf VAD.onnx [options] WAV...".into());
    }
    let t = Instant::now();
    let models = engine::load(&files[0], &files[1], threads)?;
    eprintln!("loaded in {:.0} ms", t.elapsed().as_secs_f64() * 1000.0);
    let (mut audio_s, mut busy_s, mut opening) = (0.0, 0.0, 0.0f64);
    for file in &files[2..] {
        let mut pcm = wav(file)?;
        pcm.resize(pcm.len() + (tail * 16000.0) as usize, 0);
        let t = Instant::now();
        let s = engine::open(models, "fa", &phrases, score, low_cpu, 0.0)?;
        opening = opening.max(t.elapsed().as_secs_f64());
        let (mut said, mut ended, mut fed, mut slowest) = (String::new(), None, 0, 0.0f64);
        for chunk in pcm.chunks(1600) {
            let t = Instant::now();
            let ev = engine::push(s, chunk)?;
            slowest = slowest.max(t.elapsed().as_secs_f64());
            fed += chunk.len();
            if show && ev != "[]" {
                println!("{:.1} {ev}", fed as f64 / 16000.0);
            }
            let committed = commits(&ev);
            said.push_str(&committed);
            if !committed.is_empty() && ev.contains("\"open\":[],\"tail\":[]") {
                ended = Some(fed as f64 / 16000.0);
                break;
            }
        }
        if ended.is_none() {
            said.push_str(&commits(&engine::finish(s)?));
        }
        engine::close(s);
        let (busy, audio) = (t.elapsed().as_secs_f64(), fed as f64 / 16000.0);
        audio_s += audio;
        busy_s += busy;
        let name = file.rsplit(['/', '\\']).next().unwrap_or(file).trim_end_matches(".wav");
        let ended = ended.map_or("end".to_string(), |s| format!("{s:.1}"));
        println!("{name}\t{}\t{ended}\t{:.0}x\t{:.0} ms", said.trim(), audio / busy, slowest * 1000.0);
    }
    engine::free(models);
    eprintln!("opening a session took up to {:.0} ms", opening * 1000.0);
    eprintln!("{audio_s:.1} s of audio in {busy_s:.2} s: {:.0}x realtime", audio_s / busy_s);
    Ok(())
}

/// The committed words of an event list, each with a space before it. Enough for text without escapes.
fn commits(ev: &str) -> String {
    let mut out = String::new();
    for part in ev.split("{\"type\":\"").filter(|p| p.starts_with("commit")) {
        for w in part.split("\"text\":\"").skip(1) {
            out.push(' ');
            out.push_str(w.split("\",\"start\"").next().unwrap_or(""));
        }
    }
    out
}

fn wav(path: &str) -> Result<Vec<i16>, String> {
    let b = std::fs::read(path).map_err(|e| format!("{path}: {e}"))?;
    let bad = || format!("{path}: not a 16 kHz mono 16-bit WAV");
    let u32_at = |i: usize| b.get(i..i + 4).map(|x| u32::from_le_bytes([x[0], x[1], x[2], x[3]]) as usize);
    if b.get(..4) != Some(b"RIFF") || b.get(20..28) != Some(&[1, 0, 1, 0, 0x80, 0x3e, 0, 0]) {
        return Err(bad());
    }
    let mut i = 12;
    while let (Some(id), Some(len)) = (b.get(i..i + 4), u32_at(i + 4)) {
        if id == b"data" {
            let data = &b[i + 8..(i + 8 + len).min(b.len())];
            return Ok(data.chunks_exact(2).map(|x| i16::from_le_bytes([x[0], x[1]])).collect());
        }
        i += 8 + len + (len & 1);
    }
    Err(bad())
}
