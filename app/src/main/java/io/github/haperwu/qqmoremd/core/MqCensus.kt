package io.github.haperwu.qqmoremd.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 颜色普查（诊断用）。
 *
 * 换肤要覆盖 QQ 的每一处取色点，光靠猜是效率最低的做法。
 * 这里在每个 Hook 点统计「实际流过的颜色」，启动一段时间后汇总输出，
 * 用来回答两个问题：
 *
 * 1. 某个颜色**到底从哪条路径进来的**（资源层 / 绘制层 / 背景层）；
 * 2. 哪些颜色**没被换掉**（说明还有取色点没覆盖）。
 *
 * 只统计数量，不记录调用栈，避免高频路径上的额外开销。
 */
object MqCensus {

    /** 单个采集点最多记录多少种颜色。 */
    private const val MAX_PER_SITE = 48

    /** 采集点 → (颜色 → 次数)。 */
    private val sites = ConcurrentHashMap<String, ConcurrentHashMap<Int, AtomicInteger>>()

    /** 「资源 ID + 原色 -> 新色」的映射表，用于诊断到底改了哪些颜色。 */
    private val maps = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile
    private var started = false

    /** 记录一次「原色 -> 新色」的替换。 */
    fun recordMap(id: Int, from: Int, to: Int) {
        try {
            val key = "%08X %08X->%08X".format(id, from, to)
            maps.getOrPut(key) { AtomicInteger() }.incrementAndGet()
        } catch (ignored: Throwable) {
        }
    }

    /** 记录一次取色。 */
    fun record(site: String, color: Int) {
        try {
            val map = sites.getOrPut(site) { ConcurrentHashMap() }
            if (map.size >= MAX_PER_SITE && !map.containsKey(color)) return
            map.getOrPut(color) { AtomicInteger() }.incrementAndGet()
        } catch (ignored: Throwable) {
        }
    }

    /** 启动一次延迟汇总。 */
    fun start(delayMs: Long = 25_000L) {
        if (started) return
        started = true
        Thread({
            try {
                Thread.sleep(delayMs)
                dump()
            } catch (ignored: Throwable) {
            }
        }, "qqmoremd-census").apply { isDaemon = true }.start()
    }

    /** 输出汇总。 */
    fun dump() {
        try {
            MqLog.i("---- color census ----")
            for ((site, map) in sites.entries.sortedBy { it.key }) {
                val rows = map.entries
                    .sortedByDescending { it.value.get() }
                    .take(MAX_PER_SITE)
                    .joinToString(", ") { e ->
                        val n = e.value.get()
                        "#%08X".format(e.key) + "×" + n
                    }
                MqLog.i("census $site: $rows")
            }
            if (maps.isNotEmpty()) {
                MqLog.i("census maps: " + maps.entries
                    .sortedByDescending { it.value.get() }
                    .take(240)
                    .joinToString(", ") { "%s x%d".format(it.key, it.value.get()) })
            }
            MqLog.i("---- census end ----")
        } catch (t: Throwable) {
            MqLog.e("census dump failed", t)
        }
    }
}
