package com.wwmm.app.core

import android.net.Uri
import android.provider.DocumentsContract

/**
 * 尽力把 SAF 的 treeUri 转成真实文件路径。
 *
 * SAF 本身不提供绝对路径，这里按 DocumentsProvider 的 documentId 约定解析：
 * - `primary:xxx`   -> /storage/emulated/0/xxx
 * - `<uuid>:xxx`    -> /storage/<uuid>/xxx（外置 SD 卡等）
 *
 * 这是“尽力而为”的转换：不同 ROM、第三方 DocumentsProvider（云盘等）都可能解析失败
 * 或给出不对应的路径。失败时返回 null，UI 层应提示用户改为手输真实路径 ——
 * 反正我们有 root，手输绝对路径是最可靠的方式。
 */
object SafPathUtil {

    fun treeToRealPath(treeUri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val split = docId.split(':', limit = 2)
            if (split.size != 2) return null
            val volume = split[0]
            val rel = split[1].trimEnd('/')
            val base = when (volume) {
                "primary" -> "/storage/emulated/0"
                else -> "/storage/$volume"
            }
            if (rel.isBlank()) base else "$base/$rel"
        } catch (_: Exception) {
            null
        }
    }
}
