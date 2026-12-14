package com.arkrecruit.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arkrecruit.core.RecruitSolver

/**
 * 速览卡：选完标签立即给出的一两行（+ 其他必出点名）结论。
 *
 * 左侧斜切强调条按语气上色：资深=信号黄、稳出=绿、风险=青、机械=青灰、无用=灰，
 * 与微信小程序 verdict-senior/stable/risk/mech/wasted 同一口径。
 * 没有官方素材，纯 Compose 绘制。
 */
@Composable
fun VerdictCard(verdict: RecruitSolver.Verdict, modifier: Modifier = Modifier) {
    val accent = when (verdict.tone) {
        RecruitSolver.VerdictTone.SENIOR -> RecruitColors.Rare
        RecruitSolver.VerdictTone.STABLE -> RecruitColors.Locked
        RecruitSolver.VerdictTone.RISK -> RecruitColors.Accent
        RecruitSolver.VerdictTone.MECH -> RecruitColors.Star3
        RecruitSolver.VerdictTone.WASTED -> RecruitColors.TextFaint
    }
    val line1Color = when (verdict.tone) {
        RecruitSolver.VerdictTone.SENIOR -> RecruitColors.Rare
        RecruitSolver.VerdictTone.STABLE -> RecruitColors.Locked
        RecruitSolver.VerdictTone.WASTED -> RecruitColors.TextDim
        else -> RecruitColors.TextMain
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(RecruitColors.PanelRaised.copy(alpha = 0.55f), RecruitShapes.Chip)
            .border(1.dp, accent.copy(alpha = 0.35f), RecruitShapes.Chip)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        SlashAccent(accent, Modifier.width(5.dp).height(30.dp))
        Spacer(Modifier.width(9.dp))
        Column {
            Text(
                verdict.line1,
                color = line1Color,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                verdict.line2,
                color = RecruitColors.TextDim,
                fontSize = 11.sp,
            )
            if (verdict.line3.isNotEmpty()) {
                Text(
                    verdict.line3,
                    color = accent.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
