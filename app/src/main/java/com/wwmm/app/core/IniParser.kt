package com.wwmm.app.core

/**
 * 极简 3DMigoto .ini 解析器。
 *
 * 冲突检测只关心两类行：
 * - `hash=xxxx`：3DMigoto 的纹理/资源哈希，是判断两个 MOD 是否改动同一资源的核心依据；
 * - `namespace=xxxx`：3DMigoto 的命名空间，同 namespace 的 ini 会互相覆盖（备用信息）。
 *
 * 不做完整 ini 语义解析：逐行读、忽略 `;` 与 `//` 开头的注释行，
 * 值按第一个空白或注释符截断（容忍 `hash=abc ; 注释` 的行内注释写法）。
 */
object IniParser {

    private val hashRegex = Regex("""^\s*hash\s*=\s*([^\s;]+)""", RegexOption.IGNORE_CASE)
    private val namespaceRegex = Regex("""^\s*namespace\s*=\s*([^\s;]+)""", RegexOption.IGNORE_CASE)

    data class IniResult(val hashes: List<String>, val namespaces: List<String>)

    fun parse(lines: List<String>): IniResult {
        val hashes = LinkedHashSet<String>()
        val namespaces = LinkedHashSet<String>()
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("//")) continue
            hashRegex.find(line)?.let { hashes.add(it.groupValues[1].lowercase()) }
            namespaceRegex.find(line)?.let { namespaces.add(it.groupValues[1]) }
        }
        return IniResult(hashes.toList(), namespaces.toList())
    }
}
