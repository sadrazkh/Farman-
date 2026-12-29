# Vendored copy

- Source: https://github.com/dkaraush/tinyasr
- Commit: `8bdecc4d2bdd3eb53f3c7961372f8b102ea86dd0`
- Taken: `src/`, `include/`, `Cargo.toml`, `README.md`, `LICENSE`, `LICENSE-EXCEPTION.md`.
- Changed for Farman (2026-12-29), both marked "Farman:" in the source: `Session::quiet()` tells how long the speaker has
  been silent, and `Options::max_pause` sets the silence that ends a sentence (0, the default, behaves as before).
- Left out: `models/`, `web/`, the benchmark pages.
- License: GPL-3.0-or-later, with the app store permission in `LICENSE-EXCEPTION.md`.

The model files shipped in `speech/src/main/assets/asr/` are `models/fa.tzf.gz` and `models/silero_vad.onnx.gz` of the
same commit, renamed only.
