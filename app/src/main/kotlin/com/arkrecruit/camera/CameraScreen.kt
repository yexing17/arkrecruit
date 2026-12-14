package com.arkrecruit.camera

import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 视觉规范（继承参考项目 DESIGN.md 的色板）：深色工业风 + 琥珀高亮 + 星级色。
 */
object RecruitColors {
    val Bg = Color(0xFF101418)
    val Panel = Color(0xFF1A2027)
    val PanelRaised = Color(0xFF232B34)
    val Amber = Color(0xFFFFB020)
    val TextMain = Color(0xFFE8ECF1)
    val TextDim = Color(0xFF8B96A3)
    val Border = Color(0xFF333D49)
    val Warn = Color(0xFFFF7043)
    val Star6 = Color(0xFFFF6A00)
    val Star5 = Color(0xFFFFB020)
    val Star4 = Color(0xFFB388FF)
    val StarLow = Color(0xFF9DB2C6)

    fun starColor(rarity: Int): Color = when (rarity) {
        6 -> Star6
        5 -> Star5
        4 -> Star4
        else -> StarLow
    }
}

/**
 * 主界面：相机预览 + 浮动状态胶囊 + 快门/手电/导入 + 结果面板。
 * 纯展示层，全部回调外抛给 MainActivity。
 *
 * 布局骨架：Column(预览 weight1 / 控制条 / 结果面板 260dp)，
 * 根 Box 之上再叠 PRTS 式展开面板 —— 预览始终保持组合，
 * PreviewView 不销毁重建，相机不重绑、实时投票状态不丢。
 */
@Composable
fun CameraScreen(
    state: RecruitState,
    cameraGranted: Boolean,
    onPreviewView: (PreviewView) -> Unit,
    onShutter: () -> Unit,
    onTorchToggle: () -> Unit,
    torchOn: Boolean,
    onRequestPermission: () -> Unit,
    onOpenManual: () -> Unit,
    onOpenGallery: () -> Unit,
    onExportLog: () -> Unit,
    onCorrect: () -> Unit,
    onResetLive: () -> Unit,
    /** 预览内容的宽高比（宽/高，竖屏下 <1）；null 时用 3:4 默认 */
    previewAspect: Float,
) {
    val expanded = state.panelExpanded.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RecruitColors.Bg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(RecruitColors.Bg),
        ) {
            // ---- 相机预览区 ----
            // 容器按预览内容的宽高比约束 + FIT_CENTER：内容完整填充容器、无 letterbox，
            // 取景框在容器里的归一化位置 == 在照片里的归一化位置，
            // 拍照后按同一归一化矩形裁切即「所见即所得」（M3 取景框契约）。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (cameraGranted) {
                    // 不强制满宽：竖屏 4:3 内容高是宽的 1.33 倍，满宽在多数手机上
                    // 会超出可用高度被裁 —— 取景框所见即所得契约就破了。
                    // aspectRatio 在约束内选满足比例的最大尺寸：宽够按宽、高不够按高，
                    // 任何机型内容都完整可见，归一化映射始终精确。
                    Box(
                        modifier = Modifier.aspectRatio(previewAspect),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    scaleType = PreviewView.ScaleType.FIT_CENTER
                                }.also { onPreviewView(it) }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        ViewfinderOverlay(Modifier.fillMaxSize())
                        LiveDetectionOverlay(
                            quads = state.liveQuads.value,
                            locked = state.liveLocked.value,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // 浮动状态胶囊（替掉贴边的黑色状态条，不遮挡画面）
                    StatusPill(
                        state = state,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                    )

                    // 重新识别：右侧悬浮圆钮（原控制条里的第三行挪到画面上）
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 8.dp, end = 10.dp)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0x99000000))
                            .border(1.dp, RecruitColors.Border, CircleShape)
                            .clickable(onClick = onResetLive),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("↻", color = RecruitColors.Amber, fontSize = 17.sp)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "需要相机权限",
                            color = RecruitColors.TextMain,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "本应用不联网，照片只在本地处理",
                            color = RecruitColors.TextDim,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = onRequestPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = RecruitColors.Amber),
                        ) {
                            Text("授权相机", color = RecruitColors.Bg, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // ---- 控制条 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RecruitColors.Panel)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MiniAction("相册导入", onClick = onOpenGallery)
                    MiniAction("手动输入", onClick = onOpenManual)
                }

                ShutterButton(
                    enabled = cameraGranted && !state.analyzing.value,
                    analyzing = state.analyzing.value,
                    done = state.liveProgressDone.value,
                    total = state.liveProgressTotal.value,
                    onClick = onShutter,
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MiniAction(
                        if (torchOn) "手电 开" else "手电 关",
                        color = if (torchOn) RecruitColors.Amber else RecruitColors.TextDim,
                        enabled = cameraGranted,
                        onClick = onTorchToggle,
                    )
                    MiniAction("日志导出", onClick = onExportLog)
                }
            }

            // 控制条与结果面板之间的细分隔线
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(RecruitColors.Border),
            )

            // ---- 结果面板（收起态）----
            ResultPanel(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(268.dp)
                    .background(RecruitColors.Panel),
                onCorrect = onCorrect,
                expanded = false,
            )
        }

        // PRTS 式展开面板：覆盖层 + 滑入动画（预览保持组合）
        AnimatedVisibility(
            visible = expanded,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        ) {
            ResultPanel(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .background(RecruitColors.Panel),
                onCorrect = onCorrect,
                expanded = true,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 预览区装饰
// ---------------------------------------------------------------------------

/**
 * 实时检测框 overlay（M4）：归一化四边形直接画在预览容器上 ——
 * 与取景框同一坐标契约（容器==内容），无需额外映射。
 * 未锁定时琥珀呼吸色，锁定后亮绿实心。
 */
@Composable
fun LiveDetectionOverlay(
    quads: List<FloatArray>,
    locked: Boolean,
    modifier: Modifier = Modifier,
) {
    if (quads.isEmpty()) return
    val transition = rememberInfiniteTransition(label = "detect")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val color = if (locked) Color(0xFF4CAF50) else Color(0xFFFFB020).copy(alpha = pulse)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (q in quads) {
            val path = Path().apply {
                moveTo(q[0] * w, q[1] * h)
                lineTo(q[2] * w, q[3] * h)
                lineTo(q[4] * w, q[5] * h)
                lineTo(q[6] * w, q[7] * h)
                close()
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round),
            )
        }
    }
}

/**
 * 取景框（M3）：归一化位置与 CameraBandPipeline.BandSpec.DEFAULT 严格一致 ——
 * 这里是「所见」，拍照后按同一矩形裁切是「所得」，两者必须逐像素对应。
 * 虚线外框 + 四角实心角标 + 两行参考线，帮用户一次对齐。
 */
@Composable
fun ViewfinderOverlay(modifier: Modifier = Modifier) {
    val band = com.arkrecruit.vision.CameraBandPipeline.BandSpec.DEFAULT
    BoxWithConstraints(modifier = modifier) {
        val W = maxWidth
        val H = maxHeight
        val bandW = W * (band.right - band.left)
        val bandH = H * (band.bottom - band.top)
        val offX = W * band.left
        val offY = H * band.top
        Box(
            modifier = Modifier
                .offset(x = offX, y = offY)
                .size(bandW, bandH),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val accent = Color(0xFFFFB020)
                val radius = 8.dp.toPx()
                // 虚线外框
                drawRoundRect(
                    color = accent.copy(alpha = 0.35f),
                    size = size,
                    cornerRadius = CornerRadius(radius),
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f)),
                    ),
                )
                // 两行参考线（把带子按标签两行布局三分）
                val lineColor = accent.copy(alpha = 0.16f)
                val lw = 1.dp.toPx()
                drawLine(lineColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), lw)
                drawLine(lineColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), lw)
                // 四角实心角标
                val len = 16.dp.toPx()
                val sw = 2.5.dp.toPx()
                val corner = Color(0xCCFFB020)
                fun bracket(x: Float, y: Float, dx: Float, dy: Float) {
                    drawLine(corner, Offset(x, y + dy * len), Offset(x, y), sw, cap = StrokeCap.Round)
                    drawLine(corner, Offset(x, y), Offset(x + dx * len, y), sw, cap = StrokeCap.Round)
                }
                bracket(0f, 0f, 1f, 1f)
                bracket(size.width, 0f, -1f, 1f)
                bracket(0f, size.height, 1f, -1f)
                bracket(size.width, size.height, -1f, -1f)
            }
            Text(
                "两行标签对齐进框",
                color = Color(0xCCFFB020),
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp),
            )
        }
    }
}

/** 浮动状态胶囊：识别中 / 已锁定 · 校验进度 / 常规提示，下带细进度条 */
@Composable
private fun StatusPill(state: RecruitState, modifier: Modifier = Modifier) {
    val analyzing = state.analyzing.value
    val locked = state.liveLocked.value
    val done = state.liveProgressDone.value
    val total = state.liveProgressTotal.value
    val transition = rememberInfiniteTransition(label = "status")
    val dotAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot",
    )
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier
                .background(Color(0xCC101418), RoundedCornerShape(20.dp))
                .border(1.dp, RecruitColors.Border, RoundedCornerShape(20.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                analyzing -> CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    color = RecruitColors.Amber,
                    strokeWidth = 1.8.dp,
                )
                locked -> Box(
                    Modifier
                        .size(7.dp)
                        .background(Color(0xFF4CAF50), CircleShape),
                )
                else -> Box(
                    Modifier
                        .size(7.dp)
                        .background(RecruitColors.Amber.copy(alpha = dotAlpha), CircleShape),
                )
            }
            Spacer(Modifier.width(7.dp))
            val text = when {
                analyzing -> "识别中…"
                locked && done > 0 -> "已锁定 · 校验 $done/$total"
                else -> state.statusLine.value
            }
            Text(
                text = text,
                color = RecruitColors.TextMain,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 230.dp),
            )
        }
        if (!analyzing && done in 1 until total) {
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(RecruitColors.Border),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(done.toFloat() / total)
                        .background(RecruitColors.Amber),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 控制条
// ---------------------------------------------------------------------------

/** 快门：外圈进度环（拍照识别时转圈 / 实时投票时按票数填弧），内圈实心圆钮 */
@Composable
private fun ShutterButton(
    enabled: Boolean,
    analyzing: Boolean,
    done: Int,
    total: Int,
    onClick: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "shutter")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
        ),
        label = "spin",
    )
    Box(modifier = Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawCircle(
                color = RecruitColors.Border,
                radius = size.minDimension / 2f - inset,
                style = Stroke(stroke),
            )
            when {
                analyzing -> rotate(spin) {
                    drawArc(
                        color = RecruitColors.Amber,
                        startAngle = -90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                done in 1 until total -> drawArc(
                    color = RecruitColors.Amber,
                    startAngle = -90f,
                    sweepAngle = 360f * done / total,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Box(
            modifier = Modifier
                .padding(11.dp)
                .fillMaxSize(),
        ) {
            Button(
                onClick = onClick,
                enabled = enabled,
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RecruitColors.Amber,
                    disabledContainerColor = RecruitColors.Border,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {}
        }
    }
}

/** 控制条两侧的小按钮（文字式，比 TextButton 默认高度紧凑） */
@Composable
private fun MiniAction(
    label: String,
    color: Color = RecruitColors.TextDim,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        Text(
            label,
            color = if (enabled) color else color.copy(alpha = 0.35f),
            fontSize = 12.sp,
        )
    }
}

// ---------------------------------------------------------------------------
// 结果面板
// ---------------------------------------------------------------------------

/**
 * 结果面板：收起态在页面底部（可滚动），展开态全屏（固定顶栏 + LazyColumn 内容）。
 * 按保底星级分节（PRTS 式色条标题），组合内干员卡片按自身星级着色、高星在前。
 */
@Composable
fun ResultPanel(
    state: RecruitState,
    modifier: Modifier = Modifier,
    onCorrect: () -> Unit = {},
    expanded: Boolean = false,
) {
    if (expanded) {
        Column(modifier = modifier) {
            ExpandedTopBar(state)
            ResultList(
                state = state,
                modifier = Modifier.weight(1f),
                onCorrect = onCorrect,
                expanded = true,
            )
        }
    } else {
        ResultList(
            state = state,
            modifier = modifier,
            onCorrect = onCorrect,
            expanded = false,
        )
    }
}

/** 展开面板固定顶栏：标题 + 组合数 + 收起按钮 */
@Composable
private fun ExpandedTopBar(state: RecruitState) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "公招推荐",
                    color = RecruitColors.TextMain,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${state.topCombos.size} 个组合 · 按保底星级排序",
                    color = RecruitColors.TextDim,
                    fontSize = 11.sp,
                )
            }
            TextButton(onClick = { state.panelExpanded.value = false }) {
                Text("收起 ▾", color = RecruitColors.Amber, fontSize = 13.sp)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RecruitColors.Border),
        )
    }
}

@Composable
private fun ResultList(
    state: RecruitState,
    modifier: Modifier,
    onCorrect: () -> Unit,
    expanded: Boolean,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.recognizedTags.value.isNotEmpty()) {
            item(key = "header") {
                PanelHeader(state = state, onCorrect = onCorrect, expanded = expanded)
            }
        }
        val combos = state.topCombos
        if (combos.isNotEmpty()) {
            val glyphs = state.classGlyph
            val groups = combos.groupBy { it.guaranteed }
                .toSortedMap(compareByDescending { it })
            groups.forEach { (rarity, list) ->
                item(key = "sec-$rarity") {
                    RarityHeader(rarity = rarity, count = list.size, starOf = state::starOf)
                }
                items(list, key = { combo -> "combo-" + combo.tags.joinToString("|") }) { combo ->
                    PrtsComboBlock(combo = combo, starOf = state::starOf, glyphs = glyphs)
                }
            }
            item(key = "foot") {
                Text(
                    "时长保底才是真的保底：标签可能被划掉",
                    color = RecruitColors.TextDim,
                    fontSize = 11.sp,
                )
            }
        } else if (state.noComboMessage.value != null) {
            item(key = "nomsg") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(RecruitColors.Warn.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                        .border(1.dp, RecruitColors.Warn.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        state.noComboMessage.value!!,
                        color = RecruitColors.Warn,
                        fontSize = 13.sp,
                    )
                }
            }
        } else if (state.recognizedTags.value.isEmpty()) {
            item(key = "empty") { EmptyState(state) }
        }
    }
}

/** 结果区头部：识别标签 chips + 展开入口 + 修正入口 + 不确定性提示 */
@Composable
private fun PanelHeader(state: RecruitState, onCorrect: () -> Unit, expanded: Boolean) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.recognizedTags.value.take(5).forEach { tag ->
                    TagChip(tag)
                }
            }
            if (state.analyzing.value) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = RecruitColors.Amber,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(6.dp))
            }
            if (!expanded) {
                TextButton(
                    onClick = { state.panelExpanded.value = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("展开 ▴", color = RecruitColors.Amber, fontSize = 12.sp)
                }
            }
        }
        if (state.uncertain.value) {
            Text(
                "⚠ 识别不完整或含纠错猜测，请对照游戏画面核对",
                color = RecruitColors.Warn,
                fontSize = 11.sp,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onCorrect,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("修正标签", color = RecruitColors.Amber, fontSize = 12.sp)
            }
            if (state.passPath.value.isNotEmpty() && state.passPath.value != "manual") {
                Text(
                    "${state.passPath.value} · ${state.formatElapsed()}",
                    color = RecruitColors.TextDim,
                    fontSize = 10.sp,
                )
            }
        }
    }
}

/** 星级分节标题：色条 + ★ 串 + 保底字样 + 组数，下方一条同色细分割线 */
@Composable
private fun RarityHeader(rarity: Int, count: Int, starOf: (Int) -> String) {
    val color = RecruitColors.starColor(rarity)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                starOf(rarity),
                color = color,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(6.dp))
            Text("保底", color = color.copy(alpha = 0.8f), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text("$count 组", color = RecruitColors.TextDim, fontSize = 11.sp)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(color.copy(alpha = 0.18f)),
        )
    }
}

/** 单个组合：标签 chip 行 + 推荐时长 + 说明 + 干员卡片流式网格 */
@Composable
private fun PrtsComboBlock(
    combo: RecruitState.ComboView,
    starOf: (Int) -> String,
    glyphs: Map<String, String>,
) {
    val accent = RecruitColors.starColor(combo.guaranteed)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RecruitColors.PanelRaised, RoundedCornerShape(8.dp))
            .border(
                width = 1.dp,
                color = if (combo.guaranteed >= 4) accent.copy(alpha = 0.35f) else RecruitColors.Border,
                shape = RoundedCornerShape(8.dp),
            )
            .padding(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            combo.tags.forEach { tag ->
                Box(
                    modifier = Modifier
                        .background(RecruitColors.Bg, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(tag, color = RecruitColors.TextMain, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .background(accent.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(combo.time, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            combo.summary,
            color = RecruitColors.TextDim,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 3.dp),
        )
        Spacer(Modifier.height(6.dp))
        OperatorCardFlow(combo = combo, glyphs = glyphs)
        if (combo.supportMech) {
            Text(
                "支援机械只有 1:00~3:50 能出，拉长时长必被划",
                color = RecruitColors.TextDim,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 干员卡片流式布局：按行宽估算换行（FlowRow 稳定前手工分行） */
@Composable
private fun OperatorCardFlow(
    combo: RecruitState.ComboView,
    glyphs: Map<String, String>,
) {
    // 扁平化：(rarity, name) 序列，保持星级降序
    val ops = combo.members.flatMap { (r, names) -> names.map { r to it } }
    // 卡片宽 56dp + 间距 6dp = 62dp，按行宽精确分行
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val perRow = maxOf(3, ((maxWidth.value + 6) / 62).toInt())
        val rows = ops.chunked(perRow)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (rarity, name) ->
                        OperatorCard(rarity = rarity, name = name, glyph = glyphs[name])
                    }
                }
            }
        }
    }
}

/**
 * PRTS 式干员卡：128px 头像（缺失时色块回退）+ 顶部星级 + 职业角标 + 底部名字。
 * 高星着色边框（6★橙 5★黄 4★紫），低星弱化 —— 高星干员视觉上一眼跳出。
 */
@Composable
private fun OperatorCard(rarity: Int, name: String, glyph: String?) {
    val color = RecruitColors.starColor(rarity)
    val context = LocalContext.current
    val avatar = remember(name) { Avatars.bitmap(context, name) }
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(RecruitColors.Bg)
            .border(
                width = 1.5.dp,
                color = color.copy(alpha = if (rarity >= 4) 0.9f else 0.3f),
                shape = RoundedCornerShape(6.dp),
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) {
            if (avatar != null) {
                Image(
                    bitmap = avatar,
                    contentDescription = name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                // 色块回退：星级色底 + 名字首字
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(color.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name.take(1),
                        color = color,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            // 星级条（顶部左，PRTS 风格）
            Text(
                "★".repeat(rarity.coerceIn(1, 6)),
                color = color,
                fontSize = 6.5.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .background(Color(0xAA000000))
                    .padding(horizontal = 2.dp),
            )
            // 职业角标（顶部右）
            if (glyph != null) {
                Text(
                    glyph,
                    color = RecruitColors.TextMain,
                    fontSize = 8.sp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(Color(0xAA000000))
                        .padding(horizontal = 2.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            name,
            color = RecruitColors.TextMain,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 2.dp),
        )
    }
}

/** 空态：数据加载提示 / 对准画面提示 */
@Composable
private fun EmptyState(state: RecruitState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 22.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "⌖",
            color = RecruitColors.Amber.copy(alpha = 0.35f),
            fontSize = 34.sp,
        )
        Spacer(Modifier.height(8.dp))
        val err = state.dataError.value
        if (err != null) {
            Text(err, color = RecruitColors.Warn, fontSize = 12.sp)
        } else {
            Text(
                "对准公招标签，点击快门或直接让画面停稳",
                color = RecruitColors.TextDim,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                state.dataInfo.value,
                color = RecruitColors.TextDim.copy(alpha = 0.7f),
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
fun TagChip(tag: String) {
    Box(
        modifier = Modifier
            .background(RecruitColors.PanelRaised, RoundedCornerShape(4.dp))
            .border(1.dp, RecruitColors.Border, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(tag, color = RecruitColors.TextMain, fontSize = 13.sp)
    }
}
