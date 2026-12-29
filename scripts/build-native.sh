#!/usr/bin/env bash
# Builds libfarman_asr.so for the three ABIs into speech/src/main/jniLibs. Run in Git Bash (or on Linux / macOS with
# ANDROID_NDK_HOME, cargo and the Rust targets below in place). Only needed after a change under native/.
#   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -n "${ANDROID_NDK_HOME:-}" ] || source "$root/scripts/env.sh"
api=26 # minSdk

case "$(uname -s)" in
  MINGW* | MSYS*) host=windows-x86_64 cmd=.cmd exe=.exe ndk="$(cygpath -m "$ANDROID_NDK_HOME")" ;;
  Darwin) host=darwin-x86_64 cmd= exe= ndk="$ANDROID_NDK_HOME" ;;
  *) host=linux-x86_64 cmd= exe= ndk="$ANDROID_NDK_HOME" ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"

build() { # ABI, Rust target, clang prefix, extra rustc flags
  local abi="$1" target="$2" clang="$3" flags="${4:-}" name out so
  name="CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')"
  env "${name}_LINKER=$bin/$clang$api-clang$cmd" "${name}_RUSTFLAGS=$flags" \
    cargo build --locked --release --lib --target "$target" --manifest-path "$root/native/farman-asr/Cargo.toml"
  out="$root/speech/src/main/jniLibs/$abi"
  so="$out/libfarman_asr.so"
  mkdir -p "$out"
  cp "$root/native/farman-asr/target/$target/release/libfarman_asr.so" "$so"
  # 64-bit libraries must load on devices with 16 KB pages
  if [ "$abi" != armeabi-v7a ] && "$bin/llvm-readelf$exe" -lW "$so" | awk '$1 == "LOAD" && $NF != "0x4000" { bad = 1 } END { exit !bad }'; then
    echo "$abi: not aligned to 16 KB" >&2
    exit 1
  fi
  echo "$abi: $(wc -c < "$so") bytes"
}

build arm64-v8a aarch64-linux-android aarch64-linux-android
# tinyasr's 32-bit ARM code is NEON assembly; the NDK assumes NEON on every armeabi-v7a device as well
build armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi "-C target-feature=+neon"
build x86_64 x86_64-linux-android x86_64-linux-android
