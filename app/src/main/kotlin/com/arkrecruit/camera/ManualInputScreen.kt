package com.arkrecruit.camera

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val tagSections = listOf(
    Triple("资历", "Seniority", listOf("新手", "资深干员", "高级资深干员")),
    Triple("职业", "Class", listOf("近卫干员", "狙击干员", "重装干员", "医疗干员", "辅助干员", "术师干员", "特种干员", "先锋干员")),
    Triple("位置", "Position", listOf("近战位", "远程位")),
    Triple("特性", "Trait", listOf("控场", "爆发", "治疗", "支援", "费用回复", "输出", "生存", "群攻", "防护", "减速", "削弱", "快速复活", "位移", "召唤", "支援机械", "元素")),
)

@Composable
fun ManualInputScreen(state: RecruitState, onBack: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val tags = state.manualSelected.toList()
    val solver = state.solver
    val verdict = remember(tags, solver) { solver?.quickVerdict(solver.analyze(tags)) }
    BackHandler { onBack() }

    // 速览和按钮真实占位，不覆盖网格。大字号下只让过长的速览滚动，按钮始终可达。
    BoxWithConstraints(Modifier.fillMaxSize().background(RecruitColors.Bg)) {
        val maxVerdictHeight = maxHeight * 0.32f
        val chipMinWidth = with(LocalDensity.current) { 13.sp.toDp() * 4 } + 16.dp
        val columns = ((maxWidth - 28.dp + 6.dp) / (chipMinWidth + 6.dp)).toInt().coerceIn(1, 4)
        val seniorityFits = maxWidth - 28.dp >= chipMinWidth * 3 + 42.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
                    Text("← 返回", color = RecruitColors.TextDim, fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                Text("已选 ", color = RecruitColors.TextDim, fontSize = 13.sp)
                Text("${tags.size}/5", fontFamily = RecruitFonts.Tech, fontSize = 20.sp,
                    color = RecruitColors.Accent, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = state::clearManual, enabled = tags.isNotEmpty(), contentPadding = PaddingValues(0.dp)) {
                    Text("清空", fontSize = 13.sp, color = if (tags.isEmpty()) RecruitColors.TextFaint else RecruitColors.Accent)
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
            ) {
                // 空选说明和已选项占相同行高，首次点击不把下一枚标签向下推。
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (tags.isEmpty()) {
                        Text("选择游戏中的标签，最多 5 个", color = RecruitColors.TextDim,
                            fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 12.dp))
                    }
                    tags.forEach { tag ->
                        Text(
                            "$tag  ×", color = RecruitColors.Accent, fontSize = 13.sp, lineHeight = 18.sp,
                            modifier = Modifier.clickable(onClickLabel = "移除$tag") {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                state.onManualToggle(tag)
                            }.padding(vertical = 6.dp).background(RecruitColors.Accent.copy(alpha = 0.12f), RecruitShapes.Chip)
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        )
                    }
                }
                tagSections.forEach { (title, english, options) ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Text(title, color = RecruitColors.TextMain, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
                        MicroLabel(english, color = RecruitColors.TextFaint)
                        Spacer(Modifier.height(1.dp).weight(1f).background(RecruitColors.Hairline))
                    }
                    // 资历项长度从两字到六字，宽度不足时由内容决定折行。
                    if (title == "资历" && seniorityFits) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            options.forEach { ManualTag(it, state, Modifier.weight(it.length + 2f)) }
                        }
                    } else if (title == "资历") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            options.forEach { ManualTag(it, state, Modifier) }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            options.chunked(columns).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    row.forEach { ManualTag(it, state, Modifier.weight(1f)) }
                                    repeat(minOf(columns, options.size) - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            TechHairline()
            Column(Modifier.fillMaxWidth().background(RecruitColors.Panel).padding(horizontal = 14.dp, vertical = 8.dp)) {
                if (verdict != null) {
                    key(tags) {
                        Column(Modifier.heightIn(max = maxVerdictHeight).verticalScroll(rememberScrollState())) {
                            VerdictCard(verdict, Modifier.fillMaxWidth(), compact = true)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        state.applyManual()
                    },
                    enabled = tags.isNotEmpty(),
                    shape = RecruitShapes.Button,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RecruitColors.Accent, contentColor = RecruitColors.OnAccent,
                        disabledContainerColor = RecruitColors.Border, disabledContentColor = RecruitColors.TextDim,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(if (tags.isEmpty()) "请先选择标签" else "查看全部组合", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ManualTag(tag: String, state: RecruitState, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val active = tag in state.manualSelected
    val enabled = active || state.manualSelected.size < 5
    val rarity = state.singleTagFloor[tag] ?: 0
    val bg by animateColorAsState(if (active) RecruitColors.Accent else RecruitColors.PanelRaised, label = "tagBg")
    Box(
        modifier.heightIn(min = 38.dp).clip(RecruitShapes.Chip).background(bg)
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                state.onManualToggle(tag)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tag,
            color = when {
                active -> RecruitColors.OnAccent
                enabled -> RecruitColors.TextMain
                else -> RecruitColors.TextFaint
            },
            fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 7.dp),
        )
        if (rarity >= 4) {
            Spacer(Modifier.align(Alignment.TopEnd).width(14.dp).height(3.dp)
                .background(if (active) RecruitColors.OnAccent else RecruitColors.starColor(rarity)))
        }
    }
}
