#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$RUNNER_TEMP/yue2-src"
BUILD="$RUNNER_TEMP/yue2-android-build"
NDK="$ANDROID_HOME/ndk/27.2.12479018"
REV="83b65f5d6bf4806557ef17fe763021ff4eead928"
git clone https://github.com/ServeurpersoCom/yue2.cpp.git "$WORK"
git -C "$WORK" checkout "$REV"
git -C "$WORK" submodule update --init --recursive
git -C "$WORK" apply "$ROOT/engine/yue2-jni.patch"
cmake -S "$WORK" -B "$BUILD" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_shared \
  -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8-a -DGGML_OPENMP=OFF \
  -DGGML_VULKAN=OFF -DGGML_BACKEND_DL=OFF -DBUILD_SHARED_LIBS=OFF \
  -DYUE_ENGINE_JNI="$ROOT/engine/jni/yue_jni.cpp" \
  -DCMAKE_C_FLAGS="-march=armv8-a" -DCMAKE_CXX_FLAGS="-march=armv8-a"
cmake --build "$BUILD" --target yue-engine --parallel 2
mkdir -p "$ROOT/app/src/main/jniLibs/arm64-v8a"
cp "$BUILD/libyueengine.so" "$ROOT/app/src/main/jniLibs/arm64-v8a/"
cp "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" \
  "$ROOT/app/src/main/jniLibs/arm64-v8a/"
ls -lh "$ROOT/app/src/main/jniLibs/arm64-v8a/"
