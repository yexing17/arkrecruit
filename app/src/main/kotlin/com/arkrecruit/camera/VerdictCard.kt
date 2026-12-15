package com.arkrecruit.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arkrecruit.core.RecruitSolver
import com.arkrecruit.core.RecruitSolver.VerdictTone

/** 手动页和识别面板共用同一组求解结果。星级颜色表示目标，青色只用于交互。 */
@Composable
fun VerdictCard(verdict: RecruitSolver.Verdict, modifier: Modifier = Modifier, compact: Boolean = false) {
    val pick = verdict.pick
    val accent = RecruitColors.starColor(pick.guaranteed)
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val label = when (verdict.tone) {
        VerdictTone.SENIOR -> "锁星"
        VerdictTone.STABLE -> "推荐"
        VerdictTone.RISK -> "首选"
        VerdictTone.MECH, VerdictTone.WASTED -> "短时"
    }
    Column(
        modifier = modifier
            .background(RecruitColors.PanelRaised, RecruitShapes.Card)
            .background(
                Brush.horizontalGradient(listOf(accent.copy(alpha = 0.10f), Color.Transparent)),
                RecruitShapes.Card,
            )
            .border(1.dp, accent.copy(alpha = 0.32f), RecruitShapes.Card)
            .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!largeText) {
                Text(
                    label, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold,
                    color = RecruitColors.Bg,
                    modifier = Modifier.background(accent, RecruitShapes.Chip)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                pick.label(), modifier = Modifier.weight(1f).padding(end = 8.dp),
                fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                color = RecruitColors.TextMain,
            )
            RecruitTime(pick.minTime, accent, prominent = true)
        }
        when (verdict.tone) {
            VerdictTone.SENIOR -> VerdictNote("必得 ${RecruitSolver.STAR[pick.guaranteed]} · 资深标签不会被划", accent)
            VerdictTone.MECH -> VerdictNote("目标 1★ · 仅限公招，时长不超过 3:50", RecruitColors.TextDim)
            VerdictTone.WASTED -> VerdictNote("标签保留时 ${RecruitSolver.STAR[pick.guaranteed]} · 7:40 起无法招到", RecruitColors.TextDim)
            VerdictTone.STABLE, VerdictTone.RISK -> {
                val target = starRange(pick.guaranteed, pick.ceiling)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    VerdictMetric("标签保留", target, accent)
                    VerdictMetric("时长保底", RecruitSolver.STAR[pick.timeFloor], RecruitColors.TextMain)
                }
            }
        }
        if (verdict.alternatives.isNotEmpty()) {
            val scroll = rememberScrollState()
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(RecruitColors.TextMain.copy(alpha = 0.10f)))
            // 手动页横滑查看备选，避免每多一组就抬升底栏；结果页则全部折行展示。
            FlowRow(
                modifier = if (compact) Modifier.horizontalScroll(scroll) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                VerdictNote(if (compact && scroll.maxValue > 0) "备选 ›" else "备选", RecruitColors.TextDim)
                for (item in verdict.alternatives) {
                    Text(
                        buildAnnotatedString {
                            append(item.tags.joinToString("+"))
                            withStyle(SpanStyle(color = RecruitColors.starColor(item.guaranteed), fontWeight = FontWeight.Bold)) {
                                append("\u00a0${item.guaranteed}★")
                            }
                        },
                        color = RecruitColors.TextMain, fontSize = 12.sp, lineHeight = 17.sp,
                    )
                }
                if (verdict.remaining > 0) VerdictNote("另 ${verdict.remaining} 组", RecruitColors.TextDim)
            }
        }
    }
}

internal fun starRange(low: Int, high: Int): String = if (low == high) "$low★" else "$low–$high★"

@Composable
private fun VerdictMetric(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        VerdictNote(label, RecruitColors.TextDim)
        Spacer(Modifier.width(6.dp))
        Text(value, color = color, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun VerdictNote(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
internal fun RecruitTime(time: String, color: Color, prominent: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clearAndSetSemantics { contentDescription = "推荐时长 $time" },
    ) {
        Canvas(Modifier.size(if (prominent) 15.dp else 13.dp)) {
            val stroke = 1.4.dp.toPx()
            drawCircle(color, size.minDimension / 2f - stroke / 2f, style = Stroke(stroke))
            drawLine(color, center, Offset(center.x, size.height * 0.25f), stroke, StrokeCap.Round)
            drawLine(color, center, Offset(size.width * 0.70f, size.height * 0.60f), stroke, StrokeCap.Round)
        }
        Spacer(Modifier.width(5.dp))
        Text(
            time, color = color, fontFamily = RecruitFonts.Tech, fontWeight = FontWeight.Bold,
            fontSize = if (prominent) 20.sp else 16.sp, lineHeight = if (prominent) 22.sp else 18.sp,
        )
    }
}
