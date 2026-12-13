package com.arkrecruit.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 干员数据仓库：解析 operators.json / tags.json 并构造 RecruitSolver。
 *
 * 加载原则与参考实现一致：**先全部解析校验完，再一次性交付**；
 * 任何一条非法就整体抛异常 —— 宁可「数据加载失败」让用户看到，
 * 也不给半个数据集静默算出错误结论。
 */
object OperatorRepository {

    @Serializable
    data class OpEntry(
        val name: String,
        val rarity: Int,
        val tags: List<String>,
    )

    @Serializable
    data class OperatorsFile(
        val version: Int,
        val server: String = "cn",
        val source: String = "",
        val updatedAt: String = "",
        val sha256: String = "",
        val operators: List<OpEntry>,
    )

    @Serializable
    data class TagsFile(
        val version: Int,
        val server: String = "cn",
        val updatedAt: String = "",
        val validTags: List<String>,
        val ocrAliases: Map<String, List<String>> = emptyMap(),
    )

    class DataException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private val json = Json { ignoreUnknownKeys = true }

    /** 当前支持的数据结构版本（与 tools/fetch_maa_data.py 的 DATA_VERSION 对应） */
    const val SUPPORTED_DATA_VERSION = 1

    fun parseOperators(text: String): OperatorsFile {
        val file = try {
            json.decodeFromString<OperatorsFile>(text)
        } catch (e: Exception) {
            throw DataException("operators.json 解析失败: ${e.message}", e)
        }
        if (file.version > SUPPORTED_DATA_VERSION) {
            throw DataException("operators.json 数据版本 ${file.version} 高于应用支持的 $SUPPORTED_DATA_VERSION，请升级应用")
        }
        if (file.operators.isEmpty()) throw DataException("operators.json 干员列表为空")
        val seen = HashSet<String>()
        for (op in file.operators) {
            if (op.name.isBlank()) throw DataException("存在空名干员")
            if (!seen.add(op.name)) throw DataException("干员名重复: ${op.name}")
            if (op.rarity !in 1..6) throw DataException("干员 ${op.name} 星级越界(1..6): ${op.rarity}")
            if (op.tags.isEmpty()) throw DataException("干员 ${op.name} 没有标签")
        }
        if (file.operators.size < 100) {
            throw DataException("干员总数 ${file.operators.size} 过少（<100），数据不完整")
        }
        return file
    }

    fun parseTags(text: String): TagsFile {
        val file = try {
            json.decodeFromString<TagsFile>(text)
        } catch (e: Exception) {
            throw DataException("tags.json 解析失败: ${e.message}", e)
        }
        if (file.validTags.isEmpty()) throw DataException("tags.json 合法标签为空")
        return file
    }

    /** 数据文件 → 求解器。干员标签必须在合法标签表内（与 fetch 脚本同一道防线） */
    fun loadSolver(operatorsJson: String, validTags: List<String>? = null): RecruitSolver {
        val file = parseOperators(operatorsJson)
        val ops = file.operators.map { RecruitSolver.Op(it.name, it.rarity, it.tags) }
        val solver = RecruitSolver(ops)
        if (validTags != null) {
            val valid = validTags.toSet()
            val unknown = solver.allTags - valid
            if (unknown.isNotEmpty()) {
                throw DataException("干员数据出现未知标签 $unknown —— 需要更新标签表")
            }
        }
        return solver
    }

    fun loadCorrector(tagsJson: String): TagCorrector {
        val file = parseTags(tagsJson)
        return TagCorrector(file.validTags, file.ocrAliases)
    }
}
