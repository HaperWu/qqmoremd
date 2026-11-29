# tools/listbg —— QQ 9.3.85 会话列表行背景分析工具

配合 `docs/list_background.md` 使用。**全部只读**，不改 APK、不动设备。

前置：

```bash
DEXDUMP=/home/haper/android-sdk/build-tools/36.1.0/dexdump   # 官方反汇编器
APK=.apk/qq-9.3.85.apk
DEX=.apk/dex/classes3.dex
```

## 1. `ddump.py` —— 按类切反汇编

官方 `dexdump -d` 的输出按 `Class descriptor  :` 分块，整份缓存在 `/tmp/qqwork/ddump_cache/<name>.dex.txt`
（42 个 dex 约 6.5 GB，需要时再生成）。

```bash
python3 tools/listbg/ddump.py $DEX 'Lcom/tencent/qqnt/chats/utils/ChatsColorCache;'   # 打印某个类
python3 tools/listbg/ddump.py $DEX --grep 'chats/utils'                               # 按类名过滤
```

## 2. `callsite.py` —— 调用点归属哪个 class.method

```bash
python3 tools/listbg/callsite.py /tmp/qqwork/ddump_cache/classes3.dex.txt \
        'Landroid/view/View;\.setBackground:' 'com\.tencent\.qqnt\.chats'
# → 1 处命中：com.tencent.qqnt.chats.core.itempart.background.b.a(...)
```

## 3. `find_const.py` —— 常量出现在哪些方法里

```bash
python3 tools/listbg/find_const.py /tmp/qqwork/ddump_cache/classes3.dex.txt \
        '#int 104\b' 'com\.tencent\.qqnt\.chats'
```

## 4. `axml.py` —— 解 APK 内 compiled binary XML（拿 drawable/color 真实值）

```bash
python3 tools/listbg/axml.py $APK r/l/qui_common_fill_light_primary.xml
# <selector ><item android:color="#FFFFFFFF" /></selector>
```

## 5. `extract_class.py` —— 从前人留下的 dexdump 文本 dump 里切类

```bash
python3 tools/listbg/extract_class.py /tmp/qqwork/dexdump_classes3.txt \
        'Lcom/tencent/qqnt/chats/kit/x2k/ChatRecentContactItemLayout;' -o /tmp/out.txt
```

## 6. `dxdis.py` —— 自写 DEX 解析 + Dalvik 反汇编（快速 xref / impls 扫描）

```bash
python3 tools/listbg/dxdis.py classes .apk/dex/classes3.dex      # 列类
python3 tools/listbg/dxdis.py impls  .apk/dex/classes3.dex 'Lcom/tencent/qqnt/chats/inject/background/a;'
python3 tools/listbg/dxdis.py xref   .apk/dex/classes3.dex 'Lcom/tencent/qqnt/chats/utils/ChatsColorCache;'
```

编码已用官方 dexdump 校准（见 `docs/list_background.md` §8）：
23x = A=byte1/B=byte2/C=byte3；22b = A=byte1&0xF/B=byte2/lit=byte3；35c/3rc 见文档。

## 7. `validate_against_dexdump.py` / `calib_35c.py` —— 一致性校验与位布局标定

```bash
python3 tools/listbg/validate_against_dexdump.py /tmp/qqwork/dexdump_classes3.txt \
        .apk/dex/classes3.dex 'Lcom/tencent/qqnt/chats/kit/x2k/ChatRecentContactItemLayout;'
```

## 8. `verify_snippet.sh` —— 校验 Kotlin 骨架能编译

用 gradle 缓存里的 `kotlin-compiler-embeddable` + `android.jar` + 自带 stub 编译
`docs/list_background_snippet.kt`，不引入任何新依赖。

```bash
bash tools/listbg/verify_snippet.sh
# → OK: docs/list_background_snippet.kt compiles
```
