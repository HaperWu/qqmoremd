#!/usr/bin/env bash
# 校验 docs/list_background_snippet.kt 能否编译通过。
#
# 做法：用一个自包含的 stub 文件补齐模块 API（MqHook / MqSkin / MqQuiHook / MqResHook / MqLog），
# 拿 android.jar 当 classpath，用 gradle 缓存里的 kotlin-compiler-embeddable 直接调 K2JVMCompiler。
#
# 用法： bash tools/listbg/verify_snippet.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="${TMPDIR:-/tmp}/mq_listbg_kcheck"
M2="/home/haper/.gradle/caches/modules-2/files-2.1"

find_jar() { find "$M2" -name "$1" 2>/dev/null | grep -v sources | head -1; }

KC="$(find_jar 'kotlin-compiler-embeddable-2.2.10.jar')"
STDLIB="$(find_jar 'kotlin-stdlib-2.2.10.jar')"
COR="$(find_jar 'kotlinx-coroutines-core-jvm-1.10.2.jar')"
SR="$(find_jar 'kotlin-script-runtime-2.2.10.jar')"
ANN="$(find_jar 'annotations-23.0.0.jar')"
AJ="/home/haper/android-sdk/platforms/android-36/android.jar"

for v in "$KC" "$STDLIB" "$COR" "$SR" "$ANN" "$AJ"; do
  [ -f "$v" ] || { echo "MISSING: $v"; exit 1; }
done

mkdir -p "$OUT/src"
cat > "$OUT/src/Stubs.kt" <<'EOF'
package io.github.haperwu.modernqq.core

import android.content.res.Resources

object MqHook {
    class HookCall {
        val thisObject: Any? = null
        val args: Array<Any?> = emptyArray()
        fun arg(index: Int): Any? = args.getOrNull(index)
        fun proceed(): Any? = null
        fun proceedWith(a: Array<Any?>): Any? = null
    }

    fun hookMethod(
        id: String,
        clazz: Class<*>,
        name: String,
        vararg types: Class<*>,
        handler: (HookCall) -> Any?
    ): Boolean = true

    fun hookMethod(id: String, method: java.lang.reflect.Method, handler: (HookCall) -> Any?): Boolean = true
}

object MqSkin {
    fun resolve(id: Int, original: Int, resources: Resources?): Int = original
    fun previewColor(role: String): Int = 0
}

object MqQuiHook {
    fun roleForToken(tokenShortName: String): String? = null
}

object MqResHook {
    fun invalidate() {}
}

object MqLog {
    fun i(message: String) {}
    fun w(message: String) {}
    fun e(message: String) {}
    fun v(message: String) {}
}
EOF

rm -rf "$OUT/out"
/home/haper/jdk/jdk-25/bin/java -cp "$KC:$STDLIB:$COR:$SR:$ANN" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -cp "$STDLIB:$AJ" -d "$OUT/out" \
  "$OUT/src/Stubs.kt" "$ROOT/docs/list_background_snippet.kt" 2>&1 \
  | grep -Ev '^(WARNING|Picked up)' || true

if [ -f "$OUT/out/io/github/haperwu/modernqq/core/MqChatsListBgHook.class" ]; then
  echo "OK: docs/list_background_snippet.kt compiles"
else
  echo "FAIL: compile errors above"; exit 1
fi
