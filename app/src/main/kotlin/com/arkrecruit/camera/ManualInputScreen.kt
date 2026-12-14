package com.arkrecruit.camera

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 手动输入界面：29 个合法标签按类别分组点选，最多 5 个。
 * 这是识别失败时的兜底路径，也是 M1 求解器的测试入口。
 */
@Composable
fun ManualInputScreen(
    state: RecruitState,
    onBack: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val groups = listOf(
        Triple("资历", "Seniority", listOf("新手", "资深干员", "高级资深干员")),
        Triple("职业", "Class", listOf("近卫干员", "狙击干员", "重装干员", "医疗干员", "辅助干员", "术师干员", "特种干员", "先锋干员")),
        Triple("位置", "Position", listOf("近战位", "远程位")),
        Triple("特性", "Affix", listOf("控场", "爆发", "治疗", "支援", "费用回复", "输出", "生存", "群攻", "防护", "减速", "削弱", "快速复活", "位移", "召唤", "支援机械", "元素")),
    )

    // 手动输入页独立于 CameraScreen 组合，必须自己接管返回键 ——
    // 否则系统返回直接 finish Activity，与「← 返回」行为不一致（确认项）
    BackHandler { onBack() }

    // 粘性底栏（速览卡 + 计算按钮）布局骨架：
    // Box(滚动内容 weight 占满剩余空间 / 底栏贴底)。
    // 速览卡不放滚动流里 —— 它的出现/消失/换行变化会把整个标签点选网格垂直推移，
    // tap 目标在手指下移动（v0.6.3 审查确认项）；底栏伸缩只影响滚动区底部边距。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RecruitColors.Bg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // 底部留出与底栏同量级的空间，最后一个标签分组不被遮住。
                // 底栏实际高度随速览卡内容变化，这里留宽余量（审查过：宽余量
                // 只是多一点空白，欠量才会遮内容）。
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 180.dp),
        ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                Text("← 返回", color = RecruitColors.TextDim)
            }
            Spacer(Modifier.weight(1f))
            if (state.manualSelected.isNotEmpty()) {
                TextButton(onClick = { state.clearManual() }) {
                    Text("清空", color = RecruitColors.TextDim, fontSize = 12.sp)
                }
            }
            Text(
                "已选 ${state.manualSelected.size}/5",
                color = if (state.manualSelected.isEmpty()) RecruitColors.TextDim else RecruitColors.Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }

        // 已选标签
        if (state.manualSelected.isNotEmpty()) {
            // 已选标签行可横向滚动：5 个 4 字标签在 360dp 屏已超宽，
            // 无滚动会把最后一个 chip 压成竖排/空白条（确认项）
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                state.manualSelected.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .background(RecruitColors.Accent, RecruitShapes.Chip)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                state.onManualToggle(tag)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            tag,
                            color = RecruitColors.OnAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // 装饰性微标单独占一行，不跟返回/清空/计数抢顶栏宽度
        MicroLabel(
            "Manual Input · Tags",
            color = RecruitColors.TextDim,
            modifier = Modifier.padding(top = 12.dp),
        )
        groups.forEach { (title, english, tags) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 16.dp, bottom = 7.dp),
            ) {
                SlashAccent(
                    RecruitColors.Accent.copy(alpha = 0.85f),
                    Modifier.width(5.dp).height(12.dp),
                )
                Spacer(Modifier.size(7.dp))
                Text(
                    title,
                    color = RecruitColors.TextMain,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.size(8.dp))
                MicroLabel(english, color = RecruitColors.TextDim.copy(alpha = 0.7f))
            }
            // 简单流式布局：按行排列，超出自动换行用 FlowRow 之前先手写分行
            TagFlowRows(
                tags = tags,
                selected = state.manualSelected,
                onToggle = state::onManualToggle,
                floorOf = state.singleTagFloor,
            )
        }

        Spacer(Modifier.height(16.dp))
        }

        // ---- 粘性底栏：速览卡 + 计算按钮 ----
        // 速览卡随内容伸缩时只有底栏高度变化，点选网格不动。
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(RecruitColors.Bg)
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = 8.dp),
        ) {
            // 实时速览：每点一个标签即求解一次（毫秒级），不用点「计算推荐」。
            // 与微信小程序已选条同口径，第三行点名其他必出组合。
            // key 包含 solver：数据异步加载完成的同一帧里已选集合没变也要重算
            val manualSolver = state.solver
            val manualVerdict = androidx.compose.runtime.remember(state.manualSelected.toList(), manualSolver) {
                manualSolver?.quickVerdict(manualSolver.analyze(state.manualSelected.toList()))
            }
            if (manualVerdict != null) {
                VerdictCard(
                    manualVerdict,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                )
            }
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    state.applyManual()
                },
                enabled = state.manualSelected.isNotEmpty(),
                shape = RecruitShapes.Button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RecruitColors.Accent,
                    disabledContainerColor = RecruitColors.Border,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "计算推荐（${state.manualSelected.size} 个标签） →",
                    color = RecruitColors.OnAccent,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** 简易流式标签布局：按宽度估算换行，避免依赖 FlowRow 实验 API */
@Composable
private fun TagFlowRows(
    tags: List<String>,
    selected: List<String>,
    onToggle: (String) -> Unit,
    floorOf: Map<String, Int>,
) {
    // 每个 chip 宽度估算：字符数 * 15sp + padding，一行按 5 个 2~4 字标签粗排。
    // 用 chunked 分行在视觉上足够整齐，M4 再换 FlowLayout。
    val rows = tags.chunked(4)
    rows.forEach { row ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 3.dp),
        ) {
            row.forEach { tag ->
                val haptics = LocalHapticFeedback.current
                val isSel = selected.contains(tag)
                val enabled = isSel || selected.size < 5
                val chipBg by animateColorAsState(
                    targetValue = if (isSel) RecruitColors.Accent else RecruitColors.PanelRaised,
                    label = "chipBg",
                )
                val chipText by animateColorAsState(
                    targetValue = when {
                        isSel -> RecruitColors.Bg
                        enabled -> RecruitColors.TextMain
                        else -> RecruitColors.TextDim.copy(alpha = 0.4f)
                    },
                    label = "chipText",
                )
                // PRTS 式角标：单选即可保底 4★+ 的标签右上角稀有度色块
                val floor = floorOf[tag] ?: 0
                Box(
                    modifier = Modifier
                        .background(chipBg, RecruitShapes.Chip)
                        .border(
                            1.dp,
                            if (isSel) RecruitColors.Accent else RecruitColors.Border,
                            RecruitShapes.Chip,
                        )
                        .clickable(enabled = enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggle(tag)
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        tag,
                        color = chipText,
                        fontSize = 13.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(end = if (floor >= 4) 4.dp else 0.dp),
                    )
                    if (floor >= 4) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(5.dp)
                                .background(
                                    RecruitColors.starColor(floor),
                                    CutCornerShape(topStart = 2.dp),
                                ),
                        )
                    }
                }
            }
        }
    }
}
