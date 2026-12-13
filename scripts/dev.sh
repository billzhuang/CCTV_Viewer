#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
APK="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
RELEASE_APK="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"
PKG="com.billzhuang.cctvViewer"
ACT="com.eanyatonic.cctvViewer.MainActivity"
TV_SERIAL="${TV_SERIAL:-192.168.52.111:5555}"
EMU_SERIAL="${EMU_SERIAL:-emulator-5554}"

cmd="${1:-help}"
case "$cmd" in
  build)
    (cd "$ROOT_DIR" && sh ./gradlew assembleDebug)
    ls -lh "$APK"
    ;;
  test)
    (cd "$ROOT_DIR" && sh ./gradlew testDebugUnitTest)
    ;;
  coverage)
    (cd "$ROOT_DIR" && sh ./gradlew testDebugUnitTest jacocoTestReport jacocoTestCoverageVerification)
    echo "Report: $ROOT_DIR/app/build/reports/jacoco/jacocoTestReport/html/index.html"
    ;;
  check)
    (cd "$ROOT_DIR" && sh ./gradlew qualityCheck)
    ;;
  emu-start)
    rm -rf /tmp/android-*/emu-crash* 2>/dev/null || true
    exec "$ANDROID_HOME/emulator/emulator" -avd sony_tv_sim \
      -no-window -no-audio -gpu swiftshader_indirect \
      -no-metrics -no-boot-anim -no-snapshot-load
    ;;
  emu)
    (cd "$ROOT_DIR" && sh ./gradlew assembleDebug)
    "$ADB" -s "$EMU_SERIAL" install -r --no-streaming "$APK"
    "$ADB" -s "$EMU_SERIAL" shell am start -n "$PKG/$ACT"
    ;;
  tv)
    (cd "$ROOT_DIR" && sh ./gradlew assembleRelease)
    "$ADB" connect "$TV_SERIAL" >/dev/null 2>&1 || true
    "$ADB" -s "$TV_SERIAL" install -r "$RELEASE_APK"
    "$ADB" -s "$TV_SERIAL" shell cmd package compile -m speed -f "$PKG"
    "$ADB" -s "$TV_SERIAL" shell am start -n "$PKG/$ACT"
    ;;
  snap)
    serial="${2:-$EMU_SERIAL}"
    out="${3:-/tmp/tv_snap.png}"
    "$ADB" -s "$serial" exec-out screencap -p > "$out"
    ls -lh "$out"
    ;;
  *)
    echo "Usage: $0 {build|test|coverage|check|emu-start|emu|tv|snap [serial] [out.png]}"
    ;;
esac
