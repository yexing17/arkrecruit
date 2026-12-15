package com.arkrecruit.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class CameraAction(val label: String, val description: String) {
    Gallery("相册", "相册导入"), Manual("手动", "手动输入"),
    Torch("手电", "手电筒"), Export("日志", "导出日志"),
}

/** 统一的 24 单位线图标，不依赖系统字体的符号字形。 */
@Composable
internal fun CameraTool(
    action: CameraAction,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val tint = when {
        !enabled -> RecruitColors.TextFaint
        active -> RecruitColors.Rare
        else -> RecruitColors.TextMain
    }
    Column(
        modifier.heightIn(min = 56.dp).clip(RecruitShapes.Chip)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }.semantics {
                contentDescription = action.description
                if (action == CameraAction.Torch) stateDescription = if (active) "已打开" else "已关闭"
            }.padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val u = size.minDimension / 24f
            val stroke = Stroke(1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(
                tint, Offset(u * x, u * y), Offset(u * x2, u * y2), stroke.width, StrokeCap.Round,
            )
            when (action) {
                CameraAction.Gallery -> {
                    drawRoundRect(tint, Offset(2*u, 3*u), Size(20*u, 18*u), CornerRadius(3*u), style = stroke)
                    drawCircle(tint, 1.7f*u, Offset(8*u, 9*u))
                    line(3f, 18f, 9f, 13f)
                    line(9f, 13f, 12f, 16f)
                    line(12f, 16f, 17f, 11f)
                    line(17f, 11f, 22f, 16f)
                }
                CameraAction.Manual -> {
                    repeat(4) { i ->
                        drawRoundRect(tint, Offset((3 + i % 2 * 11)*u, (3 + i / 2 * 11)*u),
                            Size(7*u, 7*u), CornerRadius(1.5f*u), style = stroke)
                    }
                }
                CameraAction.Torch -> {
                    val bolt = Path().apply {
                        moveTo(14*u, 2*u); lineTo(4*u, 14*u); lineTo(11*u, 14*u)
                        lineTo(10*u, 22*u); lineTo(20*u, 10*u); lineTo(13*u, 10*u); close()
                    }
                    if (active) drawPath(bolt, tint) else drawPath(bolt, tint, style = stroke)
                }
                CameraAction.Export -> {
                    drawPath(Path().apply {
                        moveTo(19*u, 13*u); lineTo(19*u, 7*u); lineTo(14*u, 2*u)
                        lineTo(4*u, 2*u); lineTo(4*u, 22*u); lineTo(11*u, 22*u)
                    }, tint, style = stroke)
                    line(8f, 9f, 14f, 9f); line(8f, 13f, 11f, 13f)
                    line(14f, 21f, 21f, 14f); line(15f, 14f, 21f, 14f); line(21f, 14f, 21f, 20f)
                }
            }
        }
        Text(action.label, color = if (active || !enabled) tint else RecruitColors.TextDim,
            fontSize = 12.sp, lineHeight = 16.sp)
    }
}
