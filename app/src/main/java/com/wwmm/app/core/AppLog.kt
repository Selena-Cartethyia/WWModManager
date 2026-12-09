package com.wwmm.app.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用内日志（单例）：
 * - init(context) 后写入 filesDir/logs/app-YYYYMMDD.log，按天分文件；
 * - 自动清理：只保留最近 7 个日志文件，init 时清理一次；
 * - 行格式 "MM-dd HH:mm:ss [I/tag] msg"（级别 I/E）；
 * - 可能被任意线程调用（root shell 回调、ViewModel IO 协程），全部加锁。
 *
 * 未 init 前调用 i/e/readAll/clear 都是静默 no-op，保证时序安全。
 */
object AppLog {

    private const val DIR_NAME = "logs"
    private const val FILE_PREFIX = "app-"
    private const val KEEP_COUNT = 7

    private var dir: File? = null
    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val lineTimeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    /** Application.onCreate 里调用一次 */
    fun init(context: Context) {
        synchronized(this) {
            val d = File(context.filesDir, DIR_NAME)
            if (!d.exists()) d.mkdirs()
            dir = d
            cleanup(d)
        }
    }

    /** 日志目录（未 init 时为 null，供导出/设置页展示用） */
    val logFileDir: File? get() = dir

    fun i(tag: String, msg: String) = write("I", tag, msg)

    fun e(tag: String, msg: String) = write("E", tag, msg)

    /** 按文件名（即日期）顺序拼接全部日志内容 */
    fun readAll(): String {
        synchronized(this) {
            val d = dir ?: return ""
            val files = d.listFiles { f -> f.name.startsWith(FILE_PREFIX) } ?: return ""
            return files.sortedBy { it.name }.joinToString("\n") { f ->
                try {
                    f.readText().trimEnd('\n')
                } catch (_: Exception) {
                    ""
                }
            }
        }
    }

    /** 清空全部日志文件 */
    fun clear() {
        synchronized(this) {
            val d = dir ?: return
            d.listFiles()?.forEach { it.delete() }
        }
    }

    private fun write(level: String, tag: String, msg: String) {
        synchronized(this) {
            val d = dir ?: return
            try {
                val now = Date()
                // 跨天自动切换到新文件；清理只在 init 时做，避免每次写日志都枚举目录
                val f = File(d, "$FILE_PREFIX${dayFmt.format(now)}.log")
                f.appendText("${lineTimeFmt.format(now)} [$level/$tag] $msg\n")
            } catch (_: Exception) {
                // 日志本身失败不能影响主流程
            }
        }
    }

    /** 只保留最近 KEEP_COUNT 个日志文件（文件名排序即日期排序） */
    private fun cleanup(d: File) {
        val files = d.listFiles { f -> f.name.startsWith(FILE_PREFIX) } ?: return
        if (files.size > KEEP_COUNT) {
            files.sortedBy { it.name }
                .take(files.size - KEEP_COUNT)
                .forEach { it.delete() }
        }
    }
}
