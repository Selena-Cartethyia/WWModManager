package com.wwmm.app.data

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 每个 MOD 目录内的 mod.json 元数据，结构与 PC 端 IMM 保持一致：
 * { source, installedAt, addedAt, tags, note }
 *
 * @EncodeDefault(ALWAYS) 保证默认值字段也会被写出，字段顺序与声明一致，
 * 生成的 mod.json 和 IMM 的格式对齐，PC / 手机端可以互相识别。
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ModMeta(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val source: String = "",
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val installedAt: Long = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val addedAt: Long = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val tags: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) val note: String = "",
)

/** mod.json 的统一编解码入口 */
object ModJson {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(meta: ModMeta): String = json.encodeToString(ModMeta.serializer(), meta)

    /** 容错解码：损坏的 mod.json 返回 null，上层当作默认值处理 */
    fun decode(text: String): ModMeta? = try {
        json.decodeFromString(ModMeta.serializer(), text)
    } catch (_: Exception) {
        null
    }
}
