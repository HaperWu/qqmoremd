#!/usr/bin/env bash
# 安装 qqmoremd 到设备，并在 LSPosed 里注册 + 启用（作用域 = com.tencent.mobileqq）。
#
#   ./tools/install_and_enable.sh [serial]
#
# 原理：
#   LSPosed v2.x 把「模块是否启用 / 作用域」记在 /data/adb/lspd/config/modules_config.db 里。
#   设备上没有 sqlite3，所以流程是：
#     设备 → 拉取 db(+wal+shm) → 本机 python 改写 → checkpoint 合并 WAL → 推回单个 db
#     → 删掉设备上残留的 -wal/-shm → 重启手机让 LSPosed 重新加载配置。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SERIAL="${1:-${ANDROID_SERIAL:-3B157N001GB00000}}"
PKG="io.github.haperwu.qqmoremd"
SCOPE="com.tencent.mobileqq"
APK="${ROOT}/app/build/outputs/apk/release/app-release.apk"
WORK="/tmp/qqmoremd-lspd"

adb() { command adb -s "$SERIAL" "$@"; }

echo "==> 1/6 检查 APK"
if [ ! -f "$APK" ]; then
  echo "没有找到 $APK，先执行 ./tools/build.sh" >&2
  exit 1
fi
ls -la "$APK"

echo "==> 2/6 安装"
adb install -r "$APK"

echo "==> 3/6 取得设备上的 APK 路径"
APK_PATH="$(adb shell pm path "$PKG" | head -1 | tr -d '\r' | sed 's/^package://')"
echo "    $APK_PATH"

echo "==> 4/6 拉取 LSPosed 数据库"
rm -rf "$WORK"; mkdir -p "$WORK"
for f in modules_config.db modules_config.db-wal modules_config.db-shm; do
  adb shell su -c "cp /data/adb/lspd/config/$f /data/local/tmp/$f 2>/dev/null || true"
  adb pull "/data/local/tmp/$f" "$WORK/$f" >/dev/null 2>&1 || true
done
ls -la "$WORK"

echo "==> 5/6 注册并启用模块"
python3 "$ROOT/tools/lspd_enable.py" "$WORK/modules_config.db" "$PKG" "$APK_PATH" "$SCOPE"

echo "==> 6/6 推回数据库并重启设备"
adb push "$WORK/modules_config.db" /data/local/tmp/modules_config.db >/dev/null
adb shell su -c "cp /data/local/tmp/modules_config.db /data/adb/lspd/config/modules_config.db && rm -f /data/adb/lspd/config/modules_config.db-wal /data/adb/lspd/config/modules_config.db-shm /data/local/tmp/modules_config.db* && ls -la /data/adb/lspd/config/"

echo "    重启手机…"
adb reboot
adb wait-for-device
echo "    等待开机完成…"
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  sleep 3
done
echo "==> 完成。开机后启动 QQ 即可看到效果。"
echo "    查看日志: adb -s $SERIAL logcat -s qqmoremd:* LSPosed:*"
