#!/usr/bin/env bash
# 重新编译 Clash（mihomo 1.19.35）原生内核 libclash.so 与 JNI 桥接 libclashjni.so（arm64-v8a + armeabi-v7a）。
# 使用官方 cmfa 构建标签：跳过普通安卓应用无权读取 /data/system/packages.xml 的进程包名解析，避免 TUN 启动 permission denied。
# 前置：Go 1.23+、Android NDK r26+、JDK 17、已克隆 mihomo 源码到 MIHOMO_SRC（默认 /tmp/mihomo-src）。
# 用法：cd android && bash native/build-core.sh [mihomo源码目录]
set -euo pipefail

MIHOMO_SRC="${1:-/tmp/mihomo-src}"
NDK="${ANDROID_NDK_HOME:-/home/user/android-sdk/ndk/android-ndk-r26d}"
JAVA_HOME="${JAVA_HOME:-/home/user/android-build/jdk17}"
GO_BIN="${GO_BIN:-/opt/go/bin/go}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
OUT_BASE="${OUT_BASE:-/tmp/core-build-small}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_ANDROID="$(cd "$SCRIPT_DIR/.." && pwd)"

mkdir -p "$MIHOMO_SRC/cmd/androidcore"
cp "$SCRIPT_DIR/mihomo_androidcore.go" "$MIHOMO_SRC/cmd/androidcore/main.go"

build_abi() {
  local abi="$1" goarch="$2" goarm="$3" cc_name="$4"
  mkdir -p "$OUT_BASE/$abi" "$ROOT_ANDROID/app/src/main/jniLibs/$abi"
  (
    cd "$MIHOMO_SRC"
    export CGO_ENABLED=1 GOOS=android GOARCH="$goarch"
    [ -n "$goarm" ] && export GOARM="$goarm"
    export CC="$TOOLCHAIN/$cc_name"
    export CGO_LDFLAGS="-Wl,-z,max-page-size=16384"
    "$GO_BIN" build -buildmode=c-shared -tags "cmfa no_tailscale" -trimpath -ldflags "-s -w" \
      -o "$OUT_BASE/$abi/libclash.so" ./cmd/androidcore
  )
  cp "$OUT_BASE/$abi/libclash.so" "$ROOT_ANDROID/app/src/main/jniLibs/$abi/libclash.so"
  cp "$OUT_BASE/$abi/libclash.h" "$SCRIPT_DIR/libclash-$abi.h"
  "$TOOLCHAIN/$cc_name" -shared -fPIC -O2 \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$OUT_BASE/$abi" \
    "$SCRIPT_DIR/clash_jni.c" -L"$ROOT_ANDROID/app/src/main/jniLibs/$abi" -lclash -llog \
    -Wl,-soname,libclashjni.so -Wl,-z,max-page-size=16384 \
    -o "$ROOT_ANDROID/app/src/main/jniLibs/$abi/libclashjni.so"
}

build_abi arm64-v8a arm64 "" aarch64-linux-android23-clang
build_abi armeabi-v7a arm 7 armv7a-linux-androideabi23-clang
echo "完成：$ROOT_ANDROID/app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libclash*.so"
