package com.arkrecruit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 最新数据（data/operators.json）的不变量测试。
 *
 * 与 SolverRegressionTest 的区别：
 *   回归测试钉住固定快照的**具体星级期望**（验证算法）；
 *   这里只断言**不随公招池扩员而改变的不变量**（验证数据），
 *   数据更新后算法期望可能变、这些不变量不能变。
 *
 * 数据文件不在 core 模块内（由 tools/fetch_maa_data.py 生成到仓库根的 data/），
 * 文件不存在时跳过而不是失败 —— 纯 JVM 环境下 core 应可独立测试。
 */
class FreshDataIntegrityTest {

    private fun loadFresh(): RecruitSolver? {
        val f = File("../data/operators.json")
        if (!f.exists()) return null
        return OperatorRepository.loadSolver(f.readText(), TagCorrector.DEFAULT_VALID_TAGS)
    }

    @Test
    fun `最新数据可加载且通过合法标签校验`() {
        val solver = loadFresh()
        assumeTrue("data/operators.json 不存在，跳过", solver != null)
        solver!!
        // loadSolver 内部已做：星级 1..6、标签全在合法表内、数量 ≥100、无重名
        assertTrue(solver.ops.size >= 100)
    }

    @Test
    fun `最新数据的结构性不变量`() {
        val solver = loadFresh() ?: return
        assumeTrue(File("../data/operators.json").exists())

        // 6★ 全部带高级资深、5★ 全部带资深、低星不带 —— 这是求解器锁星逻辑成立的前提
        for (op in solver.ops) {
            when {
                op.rarity == 6 -> assertTrue(
                    "6★ ${op.name} 必须带高级资深干员",
                    op.tags.contains("高级资深干员"),
                )
                op.rarity == 5 -> assertTrue(
                    "5★ ${op.name} 必须带资深干员",
                    op.tags.contains("资深干员"),
                )
                else -> assertTrue(
                    "${op.rarity}★ ${op.name} 不应带资深系标签",
                    !op.tags.contains("资深干员") && !op.tags.contains("高级资深干员"),
                )
            }
        }

        // 每个标签至少有一名干员（否则 analyze 永远不会枚举它）
        for (tag in TagCorrector.DEFAULT_VALID_TAGS) {
            assertTrue(
                "标签「$tag」在最新数据里没有任何干员 —— 要么是数据残缺，要么是游戏删了该标签（需同步改标签表）",
                solver.isKnownTag(tag),
            )
        }
    }

    @Test
    fun `资深系锁星不随数据漂移`() {
        val solver = loadFresh() ?: return
        assumeTrue(File("../data/operators.json").exists())

        // 这两条是游戏规则而非数据事实：无论池子怎么变，资深系必须锁死
        val senior = solver.analyze(listOf("资深干员")).first { it.tags.size == 1 }
        assertEquals(5, senior.guaranteed)
        assertEquals("9:00", senior.minTime)
        val top = solver.analyze(listOf("高级资深干员")).first { it.tags.size == 1 }
        assertEquals(6, top.guaranteed)
    }
}
