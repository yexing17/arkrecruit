package com.arkrecruit.camera

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import com.arkrecruit.vision.DebugLog
import java.io.File

/**
 * 调试日志落地与导出。
 *
 * 存储：filesDir/logs/debug.log，超过 384KB 时滚动为 debug.log.old（只保留一代），
 * 总占用上限 ~768KB。应用私有目录，不需要任何存储权限。
 *
 * 导出：合并两代日志 + 设备信息头，写到 cacheDir/exports/，
 * 通过 FileProvider 用系统分享发出 —— 发给谁、发不发完全由用户决定
 * （无网络权限红线下，这是唯一合规的"上传"方式）。
 */
object LogExporter {

    private const val TAG = "LogExporter"
    private const val MAX_BYTES = 384 * 1024L

    private var logFile: File? = null
    private var oldFile: File? = null
    private val writeLock = Any()

    /** config change 重建 Activity 会重复 onCreate —— handler 链不能层层自我包裹 */
    @Volatile
    private var installed = false

    /** 进程启动时调用：安装文件 sink + 未捕获异常拦截 + 写设备信息头（幂等） */
    fun init(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
        }
        try {
            val dir = File(context.filesDir, "logs").apply { mkdirs() }
            logFile = File(dir, "debug.log")
            oldFile = File(dir, "debug.log.old")

            DebugLog.sink = object : DebugLog.Sink {
                override fun write(line: String) {
                    synchronized(writeLock) {
                        try {
                            val f = logFile ?: return
                            if (f.length() > MAX_BYTES) {
                                // 滚动：旧文件只保留一代，重写而不是追加
                                f.renameTo(oldFile ?: return)
                                f.writeText("")
                            }
                            f.appendText(line + "\n")
                        } catch (_: Throwable) {}
                    }
                }
            }

            // 崩溃拦截：把未捕获异常写进日志再交还给默认 handler（照死，但留下遗言）
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    DebugLog.log("CRASH", "${thread.name}: ${throwable.javaClass.name}: ${throwable.message}\n" +
                        throwable.stackTrace.take(12).joinToString("\n") { "  at $it" })
                } catch (_: Throwable) {}
                previous?.uncaughtException(thread, throwable)
            }

            DebugLog.log("boot", deviceInfo(context))
        } catch (t: Throwable) {
            Log.w(TAG, "log init failed", t)
        }
    }

    private fun deviceInfo(context: Context): String {
        val pkg = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (_: Throwable) { null }
        return "arkrecruit v${pkg?.versionName ?: "?"} (${pkg?.longVersionCode ?: "?"}) | " +
            "${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | " +
            "${Build.SUPPORTED_ABIS?.joinToString(",") ?: "?"}"
    }

    /** 把日志合并导出到 cacheDir/exports/，返回系统分享 Intent；没有日志时返回 null */
    fun buildShareIntent(context: Context): Intent? {
        return try {
            val sb = StringBuilder()
            sb.appendLine("# arkrecruit 调试日志")
            sb.appendLine("# ${deviceInfo(context)}")
            sb.appendLine()
            // 先旧后新，保持时间顺序
            oldFile?.takeIf { it.exists() }?.let { sb.append(it.readText()) }
            logFile?.takeIf { it.exists() }?.let { sb.append(it.readText()) }
            if (sb.length < 200) return null  // 只有头部，没有实质日志

            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val export = File(exportDir, "arkrecruit-debug.txt")
            export.writeText(sb.toString())

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.logexport", export)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "arkrecruit 调试日志")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "export failed", t)
            null
        }
    }
}
