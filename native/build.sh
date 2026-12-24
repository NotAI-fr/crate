#!/bin/sh
# Builds the sound analysis for each kind of processor and puts it in the app.
# Needs Rust and the Android NDK (r28 or newer): ANDROID_NDK_HOME=/path/to/ndk native/build.sh
set -e
cd "$(dirname "$0")"
tools=$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
api=31 # minSdk
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

build() { # Rust's name, the NDK's name, Android's name, which builds of the app
    linker=CARGO_TARGET_$(echo "$1" | tr 'a-z-' 'A-Z_')_LINKER
    env "$linker=$tools/$2$api-clang" cargo build --release --locked --lib --target "$1"
    mkdir -p "../app/src/$4/jniLibs/$3"
    cp "${CARGO_TARGET_DIR:-target}/$1/release/libcrate_sound.so" "../app/src/$4/jniLibs/$3/"
}
build aarch64-linux-android aarch64-linux-android arm64-v8a main
build armv7-linux-androideabi armv7a-linux-androideabi armeabi-v7a main
build x86_64-linux-android x86_64-linux-android x86_64 debug # for simulated phones
