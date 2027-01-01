#!/bin/bash
# Builds libtinyasr_jni.so from upstream TinyASR and our JNI layer, into core/speech/src/main/jniLibs.
# The result is committed, so only whoever changes TINYASR_COMMIT or tinyasr_jni.c needs Rust and the NDK.
#   rustup target add aarch64-linux-android
set -euo pipefail

TINYASR_COMMIT=82df8aaa266baacd80f54f80459028dd24e55b31
NDK_VERSION=28.2.13676358

SPEECH="$(cd "$(dirname "$0")/.." && pwd)/core/speech"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BIN="$(echo "$SDK/ndk/$NDK_VERSION"/toolchains/llvm/prebuilt/*/bin)"
WORK="$SPEECH/build/tinyasr"
OUT="$SPEECH/src/main/jniLibs/arm64-v8a"

# Sources only: the repository also holds gigabytes of models.
if [ ! -d "$WORK" ]; then
  git clone -q --filter=blob:none --no-checkout https://github.com/dkaraush/tinyasr.git "$WORK"
  git -C "$WORK" sparse-checkout set --no-cone /src /include /Cargo.toml /LICENSE
fi
git -C "$WORK" fetch -q origin "$TINYASR_COMMIT"
git -C "$WORK" checkout -q "$TINYASR_COMMIT"

# The path of this machine must not end up in the binary.
export RUSTFLAGS="--remap-path-prefix=$WORK=tinyasr --remap-path-prefix=$HOME=~"
(cd "$WORK" && cargo build --release --features c-api --target aarch64-linux-android)

mkdir -p "$OUT"
"$BIN/clang" --target=aarch64-linux-android30 -shared -fPIC -O2 -Wall -Werror -fvisibility=hidden \
  -I"$WORK/include" "$SPEECH/src/main/cpp/tinyasr_jni.c" "$WORK/target/aarch64-linux-android/release/libtinyasr.a" \
  -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,--strip-all -Wl,--no-undefined \
  -lm -ldl -o "$OUT/libtinyasr_jni.so"
ls -l "$OUT/libtinyasr_jni.so"
