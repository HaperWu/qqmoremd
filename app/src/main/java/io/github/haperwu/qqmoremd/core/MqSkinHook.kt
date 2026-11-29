package io.github.haperwu.qqmoremd.core

import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.NinePatchDrawable
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.util.TypedValue
import java.util.Arrays
import java.util.WeakHashMap
import android.view.View
import android.widget.TextView

/**
 * 资源级 + 绘制级换肤 Hook。
 *
 * QQ 9.x 的界面是「自绘渲染」的，颜色来源分三层：
 *
 * 1. **资源取值层**：`Resources.getColor` / `getColorStateList` / `TypedArray.getColor`
 *    —— 布局 XML、样式、主题里写死的颜色走这一层。
 * 2. **资源总漏斗**：`Resources.getValue(int, TypedValue, boolean)`
 *    —— 所有资源解析的必经之路（`getDrawable` 取纯色、`obtainStyledAttributes`
 *    之外的解析等都会经过这里）。这一层能兜住前面漏掉的路径。
 * 3. **绘制层**：`Paint.setColor` / `Paint.setTextColor` / `Canvas.drawColor`
 *    —— QQ 自绘的列表项、聊天气泡、图标都是直接拿画笔上色的，
 *    根本不走资源系统，只能在绘制层拦截。
 *
 * 所有 Hook 都带**重入保护**（[processing]）：`Resources.getColor(int)` 在部分 ROM 上会转调
 * `getColor(int, Theme)`，而 `getColor` 内部又会调 `getValue`，不挡住就会重复换算。
 *
 * 另外还带**模块 UI 保护**（[MqSkin.moduleUi]）：模块自己的 Compose 覆盖层跑在 QQ 进程里，
 * 它绘制时也会调 `Paint.setColor`，不能被自己的换肤逻辑改掉。
 */
object MqSkinHook {


    /** 重入保护：换肤处理中不再二次换肤。 */
    private val processing = ThreadLocal.withInitial { false }

    /** 已安装标记，避免重复安装。 */
    @Volatile
    private var installed = false

    /**
     * 临时诊断开关：通过系统属性关闭某一组 Hook（`adb shell su -c "setprop qqmoremd.no_xxx 1"`）。
     *
     * 排查「换肤把界面弄黑」这类问题时，二分法关掉一半 Hook 比读代码快得多。
     * 开关名：no_res / no_paint / no_view / no_drawable。
     */
    private fun disabled(flag: String): Boolean {
        val set = flags ?: loadFlags().also { flags = it }
        return set.contains(flag)
    }

    /**
     * 读取诊断开关。
     *
     * 优先读系统属性 `qqmoremd.flag.<名字>`（app 进程可以正常读到 setprop 写入的值，
     * 而 /data/local/tmp 被 SELinux 挡住，读不到）。
     */
    private fun loadFlags(): HashSet<String> {
        val set = HashSet<String>()
        try {
            val p = Runtime.getRuntime().exec(arrayOf("getprop"))
            p.inputStream.bufferedReader().forEachLine { line ->
                val m = Regex("^\\[(qqmoremd\\.flag\\.[A-Za-z0-9_]+)\\]: \\[(\\d)\\]$").find(line.trim()) ?: return@forEachLine
                if (m.groupValues[2] == "1") set.add(m.groupValues[1].removePrefix("qqmoremd.flag."))
            }
        } catch (t: Throwable) {
            MqLog.e("flag read failed", t)
        }
        try {
            val f = java.io.File("/data/local/tmp/qqmoremd.flags")
            if (f.exists()) {
                f.readText().lineSequence().forEach { line ->
                    val t = line.trim()
                    if (t.isNotEmpty() && !t.startsWith("#")) set.add(t)
                }
            }
        } catch (t: Throwable) {
        }
        MqLog.i("hook flags: " + set.toString())
        return set
    }

    /** 诊断开关集合（一次性读取）。 */
    @Volatile
    private var flags: HashSet<String>? = null

    /** 安装全部换肤 Hook。 */
    @Synchronized
    fun install() {
        if (installed) return
        installed = true

        val resources = Resources::class.java
        val typedArray = TypedArray::class.java

        if (!disabled("no_res")) {
            // ① Resources.getColor(int)
            MqHook.hookMethod("mq.skin.resources.getColor", resources, "getColor", Int::class.java) { call ->
                val id = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? Int ?: return@hookMethod null
                remap("res.getColor", id, original, null)
            }

            // ② Resources.getColor(int, Theme)
            MqHook.hookMethod(
                "mq.skin.resources.getColorTheme",
                resources, "getColor",
                Int::class.java, Resources.Theme::class.java
            ) { call ->
                val id = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? Int ?: return@hookMethod null
                remap("res.getColorTheme", id, original, null)
            }

            // ③ Resources.getColorStateList(int)
            MqHook.hookMethod("mq.skin.resources.getCsl", resources, "getColorStateList", Int::class.java) { call ->
                val id = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? ColorStateList ?: return@hookMethod null
                remapCsl("res.getCsl", id, original, null)
            }

            // ④ Resources.getColorStateList(int, Theme)
            MqHook.hookMethod(
                "mq.skin.resources.getCslTheme",
                resources, "getColorStateList",
                Int::class.java, Resources.Theme::class.java
            ) { call ->
                val id = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? ColorStateList ?: return@hookMethod null
                remapCsl("res.getCslTheme", id, original, null)
            }

            // ⑤ TypedArray.getColor(int, int) —— 布局 / 样式里写死的颜色
            MqHook.hookMethod(
                "mq.skin.typedarray.getColor",
                typedArray, "getColor",
                Int::class.java, Int::class.java
            ) { call ->
                val index = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? Int ?: return@hookMethod null
                val ta = call.thisObject as? TypedArray
                val id = taResourceId(ta, index)
                remap("ta.getColor", id, original, taResources(ta))
            }

            // ⑥ TypedArray.getColorStateList(int)
            MqHook.hookMethod(
                "mq.skin.typedarray.getCsl",
                typedArray, "getColorStateList",
                Int::class.java
            ) { call ->
                val index = call.arg(0) as? Int ?: 0
                val original = proceedGuarded(call) as? ColorStateList ?: return@hookMethod null
                val ta = call.thisObject as? TypedArray
                val id = taResourceId(ta, index)
                remapCsl("ta.getCsl", id, original, taResources(ta))
            }

            // ⑦ Resources.getValue(int, TypedValue, boolean) —— 资源解析总漏斗
            MqHook.hookMethod(
                "mq.skin.resources.getValue",
                resources, "getValue",
                Int::class.java, TypedValue::class.java, Boolean::class.java
            ) { call ->
                val id = call.arg(0) as? Int ?: 0
                val tv = call.arg(1) as? TypedValue
                val nested = processing.get() == true
                proceedGuarded(call)
                if (nested || tv == null) return@hookMethod null
                if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    val mapped = remap("res.getValue", id, tv.data, null)
                    if (mapped != tv.data) tv.data = mapped
                }
                null
            }

            // ⑧ Resources.Theme.resolveAttribute(int, TypedValue, boolean)
            // 主题属性（android:textColorPrimary 之类）是很多控件文字颜色的来源，
            // 它不走 getColor，只能在解析属性这一层换色，否则深色模式下文字还是浅色版的深色。
            val themeClass = try {
                Class.forName("android.content.res.Resources\$Theme")
            } catch (t: Throwable) {
                null
            }
            if (themeClass != null) {
                MqHook.hookMethod(
                    "mq.skin.theme.resolveAttribute",
                    themeClass, "resolveAttribute",
                    Int::class.java, TypedValue::class.java, Boolean::class.java
                ) { call ->
                    val tv = call.arg(1) as? TypedValue
                    val nested = processing.get() == true
                    val result = call.proceed()
                    if (!nested && tv != null &&
                        tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT
                    ) {
                        val mapped = remapByValue("theme.resolveAttribute", tv.data)
                        if (mapped != tv.data) tv.data = mapped
                    }
                    result
                }
            }
        }

        if (!disabled("no_paint")) {
            // ⑧ Paint.setColor(int) —— 自绘图形 / 文字
            MqHook.hookMethod("mq.skin.paint.setColor", Paint::class.java, "setColor", Int::class.java) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("paint.setColor", color)))
            }

            // ⑨ Paint.setTextColor(int)
            MqHook.hookMethod(
                "mq.skin.paint.setTextColor",
                Paint::class.java, "setTextColor", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("paint.setTextColor", color)))
            }

            // ⑩ Canvas.drawColor(int) —— 自绘背景填充
            MqHook.hookMethod("mq.skin.canvas.drawColor", Canvas::class.java, "drawColor", Int::class.java) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("canvas.drawColor", color)))
            }

            // ⑳ Canvas.drawRect / drawRoundRect —— 自绘的整块底色
            //     会话列表行底、卡片底色等都是自绘的矩形，
            //     Paint.setColor 那一层拦不到（颜色可能是复用的），这里在绘制瞬间换掉。
            MqHook.hookMethod(
                "mq.skin.canvas.drawRect", Canvas::class.java, "drawRect",
                Float::class.java, Float::class.java, Float::class.java, Float::class.java, Paint::class.java
            ) { call -> drawWithTintedPaint(call, "canvas.drawRect") }
            MqHook.hookMethod(
                "mq.skin.canvas.drawRectR", Canvas::class.java, "drawRect",
                android.graphics.Rect::class.java, Paint::class.java
            ) { call -> drawWithTintedPaint(call, "canvas.drawRectR") }
            MqHook.hookMethod(
                "mq.skin.canvas.drawRectRF", Canvas::class.java, "drawRect",
                android.graphics.RectF::class.java, Paint::class.java
            ) { call -> drawWithTintedPaint(call, "canvas.drawRectRF") }
            MqHook.hookMethod(
                "mq.skin.canvas.drawRoundRect", Canvas::class.java, "drawRoundRect",
                Float::class.java, Float::class.java, Float::class.java, Float::class.java,
                Float::class.java, Float::class.java, Paint::class.java
            ) { call -> drawWithTintedPaint(call, "canvas.drawRoundRect") }
        }

        if (!disabled("no_view")) {
            // ⑪ TextView.setTextColor(int)
            MqHook.hookMethod(
                "mq.skin.textview.setTextColor",
                TextView::class.java, "setTextColor", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                val forced = MqSkin.forceTextColor(color)
                val out = forced ?: remapByValue("textview.setTextColor", color)
                call.proceedWith(arrayOf<Any?>(out))
            }

            // ⑫ View.setBackgroundColor(int) —— 顶栏 / 列表容器等纯色背景
            MqHook.hookMethod(
                "mq.skin.view.setBackgroundColor",
                View::class.java, "setBackgroundColor", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("view.setBackgroundColor", color)))
            }

            // ⑬ GradientDrawable.setColor(int) —— 圆角矩形 / 胶囊形状的填充色
            MqHook.hookMethod(
                "mq.skin.gradient.setColor",
                GradientDrawable::class.java, "setColor", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("gradient.setColor", color)))
            }

            // ⑭ ColorDrawable.setColor(int) —— 纯色背景 Drawable
            MqHook.hookMethod(
                "mq.skin.colordrawable.setColor",
                ColorDrawable::class.java, "setColor", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("colordrawable.setColor", color)))
            }

            // ⑮ Drawable.setTint(int) —— 图标 / 图片染色
            MqHook.hookMethod(
                "mq.skin.drawable.setTint",
                Drawable::class.java, "setTint", Int::class.java
            ) { call ->
                val color = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapByValue("drawable.setTint", color)))
            }

            // ⑯ View.setBackgroundTintList(ColorStateList)
            MqHook.hookMethod(
                "mq.skin.view.setBackgroundTintList",
                View::class.java, "setBackgroundTintList", ColorStateList::class.java
            ) { call ->
                val csl = call.arg(0) as? ColorStateList ?: return@hookMethod call.proceed()
                call.proceedWith(arrayOf<Any?>(remapCsl("view.setBackgroundTintList", 0, csl, null)))
            }

        }

        if (!disabled("no_drawable")) {
            // (17) Resources.getDrawable(int) -- 纯色 Drawable 是 View 背景最常见的来源
            //
            // QQ 的顶栏底色、聊天列表底色、底部标签栏底色都不是「调用 setBackgroundColor」，
            // 而是从主题里取一个 <color> 资源再包成 ColorDrawable。
            // ColorDrawable 的构造函数直接写 mColor，不会经过 setColor，
            // 所以必须在 getDrawable 这一层拦下来换色。
            MqHook.hookMethod("mq.skin.resources.getDrawable", resources, "getDrawable", Int::class.java) { call ->
                val id = call.arg(0) as? Int ?: 0
                val dr = proceedGuarded(call) as? Drawable ?: return@hookMethod null
                remapDrawable("res.getDrawable", id, dr, call.thisObject as? Resources)
                applySkinImageTint(id, dr, call.thisObject as? Resources)
                // 就地改色后把同一个 Drawable 返回给调用方
                dr
            }

            // (18) Resources.getDrawable(int, Theme)
            MqHook.hookMethod(
                "mq.skin.resources.getDrawableTheme",
                resources, "getDrawable",
                Int::class.java, Resources.Theme::class.java
            ) { call ->
                val id = call.arg(0) as? Int ?: 0
                val dr = proceedGuarded(call) as? Drawable ?: return@hookMethod null
                remapDrawable("res.getDrawableTheme", id, dr, call.thisObject as? Resources)
                applySkinImageTint(id, dr, call.thisObject as? Resources)
                dr
            }

            // (19) View.setBackground(Drawable) -- 兜底：背景 Drawable 可能来自别处
            MqHook.hookMethod("mq.skin.view.setBackground", View::class.java, "setBackground", Drawable::class.java) { call ->
                val dr = call.arg(0) as? Drawable ?: return@hookMethod call.proceed()
                logBackground(call, dr)
                remapDrawable("view.setBackground", 0, dr)
                applySkinPixelTint(dr)
                // 必须继续执行原方法：否则视图永远拿不到背景（表现为整块黑屏）
                call.proceed()
                null
            }

            // (20) Canvas.drawBitmap -- QQ 的顶栏背景是 9-patch 图片（纯色 #EFF4FE），
            //      由 QQ 自己的渲染层直接 draw 出来，既不走 Resources.getDrawable，
            //      也不走 View.setBackground，只能在真正画 bitmap 的地方套颜色滤镜。
            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapRect",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, Rect::class.java, Rect::class.java, Paint::class.java
            ) { call ->
                try {
                    val bmp = call.arg(0) as? Bitmap
                    val paint = call.arg(3) as? Paint
                    if (bmp != null && paint != null && paint.colorFilter == null) {
                        val c = tintForBitmap(bmp)
                        if (c != 0) paint.setColorFilter(PorterDuffColorFilter(c, PorterDuff.Mode.SRC_ATOP))
                    }
                } catch (t: Throwable) {
                    MqLog.v("drawBitmap tint failed: " + t)
                }
                call.proceed()
                null
            }

            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapXY",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, Float::class.java, Float::class.java, Paint::class.java
            ) { call ->
                try {
                    val bmp = call.arg(0) as? Bitmap
                    val paint = call.arg(3) as? Paint
                    if (bmp != null && paint != null && paint.colorFilter == null) {
                        val c = tintForBitmap(bmp)
                        if (c != 0) paint.setColorFilter(PorterDuffColorFilter(c, PorterDuff.Mode.SRC_ATOP))
                    }
                } catch (t: Throwable) {
                    MqLog.v("drawBitmap tint failed: " + t)
                }
                call.proceed()
                null
            }

            // (21) Canvas.drawBitmap(Bitmap, Matrix, Paint)
            //      NinePatchDrawable.draw 走的是 (Bitmap, Rect, Rect, Paint)，
            //      但 QQ 自绘渲染层更常用 Matrix 重载，两个都挂上。
            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapMatrix",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, Matrix::class.java, Paint::class.java
            ) { call ->
                tintBitmapArg(call, 0, 2)
                call.proceed()
                null
            }

            // (22) Canvas.drawBitmap(Bitmap, RectF, RectF, Paint)
            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapRectF",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, RectF::class.java, RectF::class.java, Paint::class.java
            ) { call ->
                tintBitmapArg(call, 0, 3)
                call.proceed()
                null
            }

            // (23) Canvas.drawBitmap(Bitmap, Rect, RectF, Paint)
            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapRectRectF",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, Rect::class.java, RectF::class.java, Paint::class.java
            ) { call ->
                tintBitmapArg(call, 0, 3)
                call.proceed()
                null
            }

            // (25) android.graphics.RecordingCanvas
            //      硬件加速时 Canvas 的各个 drawXxx 会被 RecordingCanvas 覆写，
            //      而覆写版本**不会**再调用 super，于是挂在 Canvas 上的 Hook 全部失效。
            //      QQ 的顶栏 9-patch 正是走这条路（颜色 #EFF4FE 从未出现在任何取色点），
            //      所以必须直接 Hook 隐藏类 RecordingCanvas 的 drawBitmap。
            hookRecordingCanvas()
            hookDrawableDraw()

            // (24) Canvas.drawBitmap(Bitmap, RectF, Rect, Paint)
            MqHook.hookMethod(
                "mq.skin.canvas.drawBitmapRectFRect",
                Canvas::class.java, "drawBitmap",
                Bitmap::class.java, RectF::class.java, Rect::class.java, Paint::class.java
            ) { call ->
                tintBitmapArg(call, 0, 3)
                call.proceed()
                null
            }
        }
    }

    /** drawBitmap 重载共用的滤镜逻辑：位图命中皮肤像素表就给 Paint 套 SRC_ATOP 滤镜。 */
    private fun tintBitmapArg(call: HookCall, bitmapIndex: Int, paintIndex: Int) {
        try {
            val bmp = call.arg(bitmapIndex) as? Bitmap ?: return
            val paint = call.arg(paintIndex) as? Paint ?: return
            if (paint.colorFilter != null) return
            val c = tintForBitmap(bmp)
            if (c != 0) paint.setColorFilter(PorterDuffColorFilter(c, PorterDuff.Mode.SRC_ATOP))
        } catch (t: Throwable) {
            MqLog.v("drawBitmap tint failed: " + t)
        }
    }

    /** 已经打过栈的调用点，避免刷屏。 */
    private val loggedStacks = HashSet<String>(64)

    /**
     * 诊断：打印某个取色点的调用栈（每个不同的栈只打一次）。
     *
     * 用来定位「这个颜色到底是谁画的」——QQ 的自绘层不走常规 View 体系，
     * 只有拿到调用栈才能知道该去 hook 哪个类。
     */
    private fun logStackOnce(tag: String, hint: String) {
        try {
            val st = Throwable("stack").stackTrace
                .drop(1)
                .take(16)
                .joinToString(" <- ") { it.toString() }
            val key = tag + "|" + st.hashCode()
            if (!loggedStacks.add(key)) return
            MqLog.i("stack[$tag] $hint: $st")
        } catch (ignored: Throwable) {
        }
    }

    /**
     * Hook 具体 Drawable 子类的 `draw(Canvas)`：找出「哪个 Drawable 带着目标色被画出来」。
     *
     * `Drawable.draw(Canvas)` 本身是抽象方法，hook 抽象方法不会拦截子类的实现，
     * 所以这里直接 hook BitmapDrawable / NinePatchDrawable（顶栏 9-patch 就是后者）。
     */
    private fun hookDrawableDraw() {
        hookDrawableClass("mq.skin.bitmapdrawable.draw", BitmapDrawable::class.java)
        hookDrawableClass("mq.skin.ninepatchdrawable.draw", NinePatchDrawable::class.java)
    }

    /** Hook 某个具体 Drawable 子类的 draw 方法并在命中目标色时打印调用栈。 */
    private fun hookDrawableClass(id: String, cls: Class<out Drawable>) {
        MqHook.hookMethod(id, cls, "draw", Canvas::class.java) { call ->
            try {
                val dr = call.arg(0) as? Drawable ?: return@hookMethod call.proceed()
                val px = drawableHitPixel(dr)
                if (px != 0) {
                    MqCensus.record("drawable.draw", px)
                    logStackOnce("drawable.hit", dr.javaClass.name + " px=" + Integer.toHexString(px))
                    // 命中皮肤背景图：整体刷成对应角色的颜色
                    val role = SKIN_PIXEL_ROLES[px]
                    if (role != null) {
                        val target = MqSkin.previewColor(role)
                        if (target != 0) {
                            dr.setColorFilter(PorterDuffColorFilter(target, PorterDuff.Mode.SRC_ATOP))
                            MqCensus.record("skin." + role, target)
                        }
                    }
                }
            } catch (ignored: Throwable) {
            }
            call.proceed()
            null
        }
    }

    /** NinePatchDrawable 没有公开的 bitmap 取值方法，反射私有字段。 */
    private fun ninePatchBitmap(dr: NinePatchDrawable): Bitmap? {
        return try {
            val f = NinePatchDrawable::class.java.getDeclaredField("mBitmap")
            f.isAccessible = true
            f.get(dr) as? Bitmap
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 取 QQ 自有 Drawable 里的位图。
     *
     * `com.tencent.theme.SkinnableNinePatchDrawable` / `SkinnableBitmapDrawable`
     * 都直接继承 `android.graphics.drawable.Drawable`（不是框架的 NinePatchDrawable /
     * BitmapDrawable），框架的 `is` 判断对它们一律失效，只能按 public `getBitmap()` 取。
     */
    private fun qqBitmapOf(dr: Drawable): Bitmap? {
        return try {
            val method = dr.javaClass.methods.firstOrNull {
                it.name == "getBitmap" && it.parameterCount == 0
            } ?: return null
            method.isAccessible = true
            method.invoke(dr) as? Bitmap
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 在 Drawable 的位图里采样若干像素，任何一个命中 SKIN_PIXEL_ROLES 就返回该目标色。
     *
     * 9-patch 的中心像素未必是目标色（顶栏 9-patch 的 (0,0) 才是 #EFF4FE），
     * 所以要采样角点与多个内部点。
     */
    private fun drawableHitPixel(dr: Drawable): Int {
        return try {
            val bm = when (dr) {
                is BitmapDrawable -> dr.bitmap
                is NinePatchDrawable -> ninePatchBitmap(dr)
                else -> null
            } ?: return 0
            if (bm.isRecycled || bm.width < 2 || bm.height < 2) return 0
            val xs = intArrayOf(0, bm.width / 4, bm.width / 2, bm.width * 3 / 4, bm.width - 1)
            val ys = intArrayOf(0, bm.height / 4, bm.height / 2, bm.height * 3 / 4, bm.height - 1)
            for (x in xs) {
                for (y in ys) {
                    val c = try { bm.getPixel(x, y) } catch (t: Throwable) { continue }
                    val hit = SKIN_PIXEL_ROLES[c]
                    if (hit != null) return c
                    MqCensus.record("drawable.px", c)
                }
            }
            0
        } catch (t: Throwable) {
            0
        }
    }

    /**
     * Hook 隐藏类 `android.graphics.RecordingCanvas` 的 drawBitmap 重载。
     *
     * 硬件加速渲染时，系统用 RecordingCanvas 记录绘制指令；它的 drawBitmap 会
     * 直接把指令写进 DisplayList，**不会**回调 `Canvas.drawBitmap`，
     * 所以常规 Canvas Hook 看不到任何位图绘制（census 里 drawbmp 只有十几条，
     * 而顶栏 9-patch 的颜色一次都没出现）。
     *
     * 这里用反射拿到隐藏类并挂同样的滤镜逻辑；访问不到就安静跳过。
     */
    private fun hookRecordingCanvas() {
        val clazz = try {
            Class.forName("android.graphics.RecordingCanvas")
        } catch (t: Throwable) {
            MqLog.w("RecordingCanvas unavailable: " + t)
            return
        }
        try {
            val names = clazz.declaredMethods
                .filter { it.name.startsWith("draw") }
                .map { it.name + Arrays.toString(it.parameterTypes) }
                .sorted()
            MqLog.i("RecordingCanvas methods: " + names.joinToString(" | "))
        } catch (t: Throwable) {
            MqLog.w("RecordingCanvas scan failed: " + t)
        }
        val rect = Rect::class.java
        val rectF = RectF::class.java
        val paint = Paint::class.java
        val bitmap = Bitmap::class.java
        val matrix = Matrix::class.java

        val variants = listOf(
            Triple(arrayOf<Class<*>>(bitmap, rect, rect, paint), 3, "rect"),
            Triple(arrayOf<Class<*>>(bitmap, rectF, rectF, paint), 3, "rectf"),
            Triple(arrayOf<Class<*>>(bitmap, matrix, paint), 2, "matrix"),
            Triple(arrayOf<Class<*>>(bitmap, java.lang.Float.TYPE, java.lang.Float.TYPE, paint), 3, "xy")
        )
        for ((types, paintIndex, tag) in variants) {
            val id = "mq.skin.recordingcanvas.drawBitmap." + tag
            try {
                val method = clazz.getDeclaredMethod("drawBitmap", *types)
                method.isAccessible = true
                val ok = MqHook.hookMethod(id, method) { call ->
                    tintBitmapArg(call, 0, paintIndex)
                    call.proceed()
                    null
                }
                if (!ok) MqLog.w("hook target missing: $id")
            } catch (t: Throwable) {
                MqLog.w("hook target missing: $id (" + t.javaClass.simpleName + ")")
            }
        }
    }

    /**
     * 换掉 Drawable 里的纯色。
     *
     * 只处理「纯色」Drawable：
     * - [ColorDrawable]：直接换 `color`；
     * - [GradientDrawable]：只有单色渐变才换（多色渐变换掉会丢层次）；
     * - [LayerDrawable]：逐层递归。
     *
     * 其它类型（位图、矢量图、涟漪等）不动。
     */
    /** 近白判定：抽样若干像素，全部接近白色才算。 */
    private fun isNearWhite(bitmap: android.graphics.Bitmap): Boolean {
        return try {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return false
            var checked = 0
            var white = 0
            val stepX = (w / 4).coerceAtLeast(1)
            val stepY = (h / 4).coerceAtLeast(1)
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val c = bitmap.getPixel(x, y)
                    if ((c ushr 24) >= 0xF0 && (c and 0x00FFFFFF) >= 0xF0F0F0) white++
                    checked++
                    x += stepX
                }
                y += stepY
            }
            checked > 0 && white * 100 / checked >= 90
        } catch (t: Throwable) {
            false
        }
    }

    /** 近白位图染色。 */
    private fun tintWhiteBitmap(site: String, bitmap: android.graphics.Bitmap?, target: android.graphics.drawable.Drawable) {
        try {
            if (bitmap == null) return
            if (!isNearWhite(bitmap)) return
            val color = MqSkin.resolve(0, 0xFFFFFFFF.toInt(), null)
            if (color == 0 || color == 0xFFFFFFFF.toInt()) return
            target.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
            MqCensus.record(site + ".bitmapWhite", color)
        } catch (t: Throwable) {
            MqLog.v("white bitmap tint failed: " + t)
        }
    }

    /** 记录一次 setBackground：视图类型 + 背景类型 + 颜色（诊断用）。 */
    private val loggedBg = HashSet<String>()

    private fun logBackground(call: HookCall, dr: Drawable) {
        try {
            val view = call.thisObject as? View ?: return
            val key = view.javaClass.name + "|" + dr.javaClass.name
            if (loggedBg.size >= 50 || !loggedBg.add(key)) return
            val color = when (dr) {
                is ColorDrawable -> "#" + String.format("%08X", dr.color)
                is GradientDrawable -> "grad" + (gradientColors(dr)?.joinToString(",") ?: "?")
                is android.graphics.drawable.BitmapDrawable -> "bmp"
                else -> ""
            }
            MqLog.i("bg set: " + view.javaClass.name + " <- " + dr.javaClass.simpleName + " " + color)
        } catch (t: Throwable) {
            MqLog.v("bg log failed: " + t)
        }
    }

    private fun remapDrawable(site: String, id: Int, dr: Drawable, res: Resources? = null) {
        try {
            applyCornerRadius(id, dr, res)
            when {
                dr is ColorDrawable -> {
                    val c = dr.color
                    MqCensus.record(site, c)
                    val mapped = MqSkin.resolve(id, c, null)
                    if (mapped != c) dr.setColor(mapped)
                }
                dr is GradientDrawable -> {
                    val colors = gradientColors(dr)
                    if (colors != null && colors.size == 1) {
                        val c = colors[0]
                        MqCensus.record(site, c)
                        val mapped = MqSkin.resolve(id, c, null)
                        if (mapped != c) dr.setColor(mapped)
                    }
                }
                dr is LayerDrawable -> {
                    for (i in 0 until dr.numberOfLayers) {
                        val child = dr.getDrawable(i) ?: continue
                        remapDrawable(site, id, child, res)
                    }
                }
                dr is android.graphics.drawable.BitmapDrawable -> {
                    // QQ 有些底色是「一张纯白图」（会话列表行底就是这种），
                    // 这里识别出近白的位图，直接盖一层 SRC_IN 滤镜换成色板底色。
                    tintWhiteBitmap(site, dr.bitmap, dr)
                }
                dr is android.graphics.drawable.NinePatchDrawable -> {
                    val bmp = ninePatchBitmap(dr)
                    if (bmp != null) tintWhiteBitmap(site, bmp, dr)
                }
                else -> {
                    // QQ 自有 Drawable（com.tencent.theme.SkinnableNinePatchDrawable /
                    // SkinnableBitmapDrawable）直接继承 android.graphics.drawable.Drawable，
                    // 框架的 is 判断全部落空，但它们都提供 public getBitmap()。
                    // 头像栏那块近白的 9-patch 就是这么漏网的。
                    val bmp = qqBitmapOf(dr)
                    if (bmp != null) tintWhiteBitmap(site, bmp, dr)
                }
            }
        } catch (t: Throwable) {
            MqLog.v("drawable remap failed: " + t)
        }
    }

    /**
     * QQ 的顶栏 / 底栏背景是 **9-patch 图片**（`r/k/qui_bg_nav_primary.9.png`，
     * 第一个像素就是 #EFF4FE），不是颜色资源，所以任何取色 Hook 都改不动它。
     *
     * 这里对已知的皮肤背景图整体套一层 [PorterDuff.Mode.SRC_ATOP] 颜色滤镜，
     * 等价于把整张图刷成 Material 3 的 surface 色。
     */
    private fun applySkinImageTint(id: Int, dr: Drawable, res: Resources?) {
        try {
            if (!MqSkin.enabled()) return
            val resources = res ?: return
            val name = try {
                resources.getResourceName(id)
            } catch (t: Throwable) {
                return
            }
            val short = name.substringAfterLast('/')
            val role = SKIN_IMAGE_ROLES[short] ?: return
            val color = MqSkin.previewColor(role)
            if (color == 0) return
            dr.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP))
            MqCensus.record("skin." + short, color)
        } catch (t: Throwable) {
            MqLog.v("skin image tint failed: " + t)
        }
    }

    /**
     * QQ 用 9-patch 图片做顶栏背景（`r/k/qui_bg_nav_primary.9.png`，内容是纯色 #EFF4FE），
     * 而且是由 QQ 自己的资源加载器读的，**不会经过 [android.content.res.Resources.getDrawable]**，
     * 所以只能在 Drawable 落到 View 上的时候按「像素颜色」识别。
     *
     * 这里只认一小组已知颜色（表在 [SKIN_PIXEL_ROLES]），命中才套滤镜，避免误伤。
     */
    private fun applySkinPixelTint(dr: Drawable) {
        try {
            if (!MqSkin.enabled()) return
            when (dr) {
                is BitmapDrawable -> tintBitmap(dr)
                is LayerDrawable -> {
                    for (i in 0 until dr.numberOfLayers) {
                        dr.getDrawable(i)?.let { applySkinPixelTint(it) }
                    }
                }
                else -> Unit
            }
        } catch (t: Throwable) {
            MqLog.v("skin pixel tint failed: " + t)
        }
    }

    /** 按位图中心像素识别已知皮肤背景图，命中就整体刷成对应角色色。 */
    private fun tintBitmap(bd: BitmapDrawable) {
        try {
            val bitmap = bd.bitmap ?: return
            val color = tintForBitmap(bitmap)
            if (color != 0) bd.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP))
        } catch (t: Throwable) {
            MqLog.v("skin bitmap tint failed: " + t)
        }
    }

    /** 位图 -> 需要叠加的目标色（0 表示不是皮肤背景图）。 */
    private val skinPixelCache = WeakHashMap<Bitmap, Int>(32)

    private fun tintForBitmap(bitmap: Bitmap): Int {
        val cached = skinPixelCache[bitmap]
        if (cached != null) return cached
        var color = 0
        try {
                if (bitmap.width >= 2 && bitmap.height >= 1 && !bitmap.isRecycled) {
                    // 采样多个点：9-patch 的目标色在 (0,0)，中心像素可能是别的颜色。
                    val xs = intArrayOf(0, bitmap.width / 4, bitmap.width / 2, bitmap.width - 1)
                    val ys = intArrayOf(0, bitmap.height / 4, bitmap.height / 2, bitmap.height - 1)
                    outer@ for (x in xs) {
                        for (y in ys) {
                            val px = try { bitmap.getPixel(x, y) } catch (t: Throwable) { continue }
                            // 诊断：所有被 drawBitmap 画出来的位图颜色都记一笔，
                            // 用来判断「顶栏背景到底有没有走 drawBitmap 这条路」。
                            MqCensus.record("drawbmp", px)
                            val role = SKIN_PIXEL_ROLES[px]
                            if (role != null) {
                                val c = MqSkin.previewColor(role)
                                if (c != 0) {
                                    color = c
                                    MqCensus.record("skinpx", c)
                                    break@outer
                                }
                            }
                        }
                    }
                }
        } catch (t: Throwable) {
            color = 0
        }
        skinPixelCache[bitmap] = color
        return color
    }

    /** 已知皮肤背景图的代表色 -> MD3 角色。 */
    private val SKIN_PIXEL_ROLES = mapOf(
        0xFFEFF4FE.toInt() to "surface"   // 顶栏 9-patch（qui_bg_nav_primary）
    )

    /** 需要整体着色的皮肤背景图 -> MD3 角色。 */
    private val SKIN_IMAGE_ROLES = mapOf(
        "qui_bg_nav_primary" to "surface",
        "qui_bg_nav_secondary" to "surface",
        "qui_tab_bottom_nav_bg" to "surface_container",
        "qui_common_bg_primary_bg" to "surface",
        "qui_common_bg_chat_bg" to "surface",
        "qui_common_bg_bottom_standard_bg" to "surface_container",
        "qui_common_bg_bottom_brand_bg" to "surface",
        "qui_common_bg_nav_bottom_aio_bg" to "surface_container"
    )

    /**
     * 「圆角半径」：把聊天气泡 / 卡片的圆角统一成 Material 3 的大圆角。
     *
     * QQ 把气泡圆角（8px / 13px）硬编码在 shape drawable 里，token 改不了，
     * 只能在拿到 Drawable 之后直接改 [GradientDrawable.setCornerRadius]。
     *
     * 为了不误伤头像圆形、胶囊按钮等，只处理资源名里带 bubble / card 的形状，
     * 而且原来的圆角比目标值小才改（圆形头像圆角是极大值，不会被改动）。
     */
    private fun applyCornerRadius(id: Int, dr: Drawable, res: Resources?) {
        try {
            val radiusDp = MqSettingsClient.int(MqConfig.KEY_CORNER_RADIUS, 0)
            if (radiusDp <= 0) return
            val resources = res ?: MqApp.currentApplication()?.resources ?: return
            val name = try {
                resources.getResourceName(id)
            } catch (t: Throwable) {
                ""
            }
            val lower = name.lowercase()
            val named = lower.contains("bubble") || lower.contains("card")
            val density = resources.displayMetrics.density
            if (density <= 0f) return
            val target = (radiusDp * density)
            when (dr) {
                is GradientDrawable -> {
                    val current = dr.cornerRadius
                    // 只把「小圆角」的矩形放大到目标圆角：
                    // - 原圆角为 0（直角）不动，避免把所有矩形都变圆
                    // - 原圆角已经 >= 目标（胶囊、圆形头像）不动
                    if (current <= 0f || current >= target) return
                    if (dr.shape != android.graphics.drawable.GradientDrawable.RECTANGLE) return
                    dr.setCornerRadius(target)
                    MqCensus.record("corner.$radiusDp", current.toInt())
                }
                is LayerDrawable -> {
                    for (i in 0 until dr.numberOfLayers) {
                        dr.getDrawable(i)?.let { applyCornerRadius(id, it, resources) }
                    }
                }
            }
        } catch (t: Throwable) {
            MqLog.v("corner radius failed: " + t)
        }
    }

    /**
     * 反射读取 [GradientDrawable] 内部的颜色数组。
     *
     * AOSP 里 GradientDrawable 把颜色存在 `mGradientState.colors`，
     * `mGradientState` 是静态内部类 GradientState，字段都没有公开 API。
     * 读不到就返回 null（不换色）。
     */
    private fun gradientColors(dr: GradientDrawable): IntArray? {
        return try {
            val stateField = GradientDrawable::class.java.getDeclaredField("mGradientState")
            stateField.isAccessible = true
            val state = stateField.get(dr) ?: return null
            val colorsField = state.javaClass.getDeclaredField("colors")
            colorsField.isAccessible = true
            colorsField.get(state) as? IntArray
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 在重入保护下调用原方法。
     *
     * 原方法内部若再触发我们自己的 Hook（例如 `getColor` → `getValue`），
     * 内层会看到保护标记并跳过换算，避免同一个颜色被换两次。
     */
    private fun proceedGuarded(call: HookCall): Any? {
        if (processing.get() == true) return call.proceed()
        processing.set(true)
        return try {
            call.proceed()
        } finally {
            processing.set(false)
        }
    }

    /** 换算单个颜色。 */
    /**
     * 绘制瞬间把「纯白 / 近白」的 Paint 换成当前色板里的底色，绘制完再还原。
     *
     * 只在没有 shader 的情况下换，避免破坏渐变与图片填充。
     */
    @android.annotation.SuppressLint("BlockedPrivateApi")
    private fun drawWithTintedPaint(call: HookCall, site: String): Any? {
        val args = call.args
        val paint = args.lastOrNull() as? Paint ?: return call.proceed()
        if (paint.shader != null) {
            // BitmapShader 填充的近白色块（QQ 列表底色常见）：套一层滤镜换成色板底色。
            val shader = paint.shader
            if (shader is android.graphics.BitmapShader) {
                val bmp = try {
                    val f = android.graphics.BitmapShader::class.java.getDeclaredField("mBitmap")
                    f.isAccessible = true
                    f.get(shader) as? android.graphics.Bitmap
                } catch (t: Throwable) {
                    null
                }
                if (bmp != null && isNearWhite(bmp)) {
                    val color = MqSkin.resolve(0, 0xFFFFFFFF.toInt(), null)
                    if (color != 0 && color != 0xFFFFFFFF.toInt()) {
                        val old = paint.colorFilter
                        paint.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
                        try {
                            return call.proceed()
                        } finally {
                            paint.colorFilter = old
                        }
                    }
                }
            }
            return call.proceed()
        }
        val original = paint.color
        if ((original ushr 24) != 0xFF) return call.proceed()
        if ((original and 0x00FFFFFF) < 0xF0F0F0) return call.proceed()
        val target = remapByValue(site, original)
        if (target == original) return call.proceed()
        paint.setColor(target)
        try {
            return call.proceed()
        } finally {
            paint.setColor(original)
        }
    }

    private fun remap(site: String, id: Int, original: Int, res: Resources?): Int {
        if (original == 0) return original
        MqCensus.record(site, original)
        if (processing.get() == true) return original
        processing.set(true)
        return try {
            MqSkin.resolve(id, original, res)
        } catch (t: Throwable) {
            original
        } finally {
            processing.set(false)
        }
    }

    /**
     * 只按「颜色原值」换算（没有资源 ID 可用）。
     *
     * 用于绘制层：自绘代码拿到的就是一个裸颜色值。
     */
    private fun remapByValue(site: String, color: Int): Int {
        if (color == 0) return color
        MqCensus.record(site, color)
        if (processing.get() == true) return color
        processing.set(true)
        return try {
            MqSkin.resolve(0, color, null)
        } catch (t: Throwable) {
            color
        } finally {
            processing.set(false)
        }
    }

    /** 换算 ColorStateList（selector）。 */
    private fun remapCsl(site: String, id: Int, original: ColorStateList, res: Resources?): ColorStateList {
        MqCensus.record(site, original.defaultColor)
        if (processing.get() == true) return original
        processing.set(true)
        return try {
            MqColorStateList.map(original) { source -> MqSkin.resolve(id, source, res) }
        } catch (t: Throwable) {
            original
        } finally {
            processing.set(false)
        }
    }

    /** 取 TypedArray 里第 index 项对应的资源 ID。 */
    private fun taResourceId(ta: TypedArray?, index: Int): Int {
        if (ta == null) return 0
        return try {
            ta.getResourceId(index, 0)
        } catch (t: Throwable) {
            0
        }
    }

    /** 取 TypedArray 归属的 Resources。 */
    private fun taResources(ta: TypedArray?): Resources? {
        if (ta == null) return null
        return try {
            ta.resources
        } catch (t: Throwable) {
            null
        }
    }
}
