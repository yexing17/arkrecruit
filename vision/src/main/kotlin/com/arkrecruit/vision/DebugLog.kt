package com.arkrecruit.vision

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 调试日志门面：vision 模块不依赖 app 层，由 app 在启动时注入 [Sink]。
 * 未注入时所有 log 调用是零开销 no-op（JVM 单元测试场景）。
 *
 * 设计约束：
 *   · 无网络权限红线 —— 日志只写本地文件，导出靠用户手动分享；
 *   · 日志内容可能含 OCR 原始文本（用户自己截图的内容），绝不自动外发；
 *   · 任何日志路径的异常都必须吞掉 —— 诊断设施本身绝不能弄崩识别流水线。
 */
object DebugLog {

    interface Sink {
        /** 追加一行（实现方负责线程安全与持久化） */
        fun write(line: String)
    }

    @Volatile
    var sink: Sink? = null

    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    private val lock = Any()

    fun log(tag: String, msg: String) {
        val s = sink ?: return
        try {
            val ts = synchronized(lock) { fmt.format(Date()) }
            s.write("$ts [$tag] $msg")
        } catch (_: Throwable) {
            // 诊断设施不能影响主流程
        }
    }

    /** 长文本截断，防止整屏 OCR 原文把日志撑爆 */
    fun truncate(s: String, max: Int = 160): String =
        if (s.length <= max) s else s.take(max) + "…(+${s.length - max})"
}
