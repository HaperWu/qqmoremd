#!/usr/bin/env bash
# 构建 ModernQQ（release APK，带正式签名）。
#
#   ./tools/build.sh              # release
#   ./tools/build.sh debug        # debug
#
# 本机要点：
#   - 系统默认 java 是 JRE（没有 javac），Gradle toolchain 需要完整 JDK，
#     所以这里强制 JAVA_HOME 指向 tools/build.sh 顶部 JDK 变量指定的目录；
#   - Android SDK 路径写在 local.properties（sdk.dir），也可被 ANDROID_HOME 覆盖。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

JDK_HOME="${MODERNQQ_JAVA_HOME:-/home/haper/jdk/jdk-25}"
if [ -x "$JDK_HOME/bin/javac" ]; then
  export JAVA_HOME="$JDK_HOME"
  export PATH="$JAVA_HOME/bin:$PATH"
else
  echo "[warn] $JDK_HOME 里没有 javac，回落到系统默认 java" >&2
fi

export ANDROID_HOME="${ANDROID_HOME:-/home/haper/android-sdk}"

VARIANT="${1:-release}"
case "$VARIANT" in
  release) TASK=":app:assembleRelease" ;;
  debug)   TASK=":app:assembleDebug" ;;
  *)       TASK=":app:assemble${VARIANT^}" ;;
esac

cd "$ROOT"
exec ./gradlew "$TASK" --console=plain "$@"
