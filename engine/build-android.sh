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
# Vulkan needs C++ headers that the NDK does not ship
DEPS="$RUNNER_TEMP/vk-deps"
build_vulkan() {
  git clone --depth 1 -b v1.3.296 https://github.com/KhronosGroup/Vulkan-Headers.git "$RUNNER_TEMP/vkh" &&
  git clone --depth 1 -b vulkan-sdk-1.3.296.0 https://github.com/KhronosGroup/SPIRV-Headers.git "$RUNNER_TEMP/spv" &&
  cmake -S "$RUNNER_TEMP/vkh" -B "$RUNNER_TEMP/vkh-build" -DCMAKE_INSTALL_PREFIX="$DEPS" &&
  cmake --install "$RUNNER_TEMP/vkh-build" &&
  cmake -S "$RUNNER_TEMP/spv" -B "$RUNNER_TEMP/spv-build" -DCMAKE_INSTALL_PREFIX="$DEPS" &&
  cmake --install "$RUNNER_TEMP/spv-build" &&
  configure android-28 ON \
    -DVulkan_INCLUDE_DIR="$DEPS/include" \
    -DVulkan_LIBRARY="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/28/libvulkan.so" \
    -DVulkan_GLSLC_EXECUTABLE="$NDK/shader-tools/linux-x86_64/glslc" \
    -DSPIRV-Headers_DIR="$DEPS/share/cmake/SPIRV-Headers" \
    -DCMAKE_CXX_FLAGS="-isystem $DEPS/include" &&
  cmake --build "$BUILD" --target yue-engine --parallel 2
}
configure() {
  local platform="$1" vulkan="$2"; shift 2
  cmake -S "$WORK" -B "$BUILD" \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM="$platform" -DANDROID_STL=c++_shared \
    -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16 -DGGML_OPENMP=OFF \
    -DGGML_VULKAN="$vulkan" -DGGML_BACKEND_DL=OFF -DBUILD_SHARED_LIBS=OFF \
    -DYUE_ENGINE_JNI="$ROOT/engine/jni/yue_jni.cpp" "$@"
}
# If the Vulkan build fails, still deliver a working CPU-only app
if ! build_vulkan; then
  echo "::warning::Vulkan-Build fehlgeschlagen, baue nur CPU-Version"
  rm -rf "$BUILD"
  configure android-26 OFF
  cmake --build "$BUILD" --target yue-engine --parallel 2
fi
mkdir -p "$ROOT/app/src/main/jniLibs/arm64-v8a"
cp "$BUILD/libyueengine.so" "$ROOT/app/src/main/jniLibs/arm64-v8a/"
cp "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" \
  "$ROOT/app/src/main/jniLibs/arm64-v8a/"
ls -lh "$ROOT/app/src/main/jniLibs/arm64-v8a/"
