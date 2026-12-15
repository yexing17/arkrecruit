package com.arkrecruit.camera

import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 视觉规范：明日方舟式深色科幻平面语言 ——
 * 石墨底 + 青色操作 + 稀有度高亮 + 切角 + 菱形状态点 +
 * 等宽数字/英文微标（mono micro-label）+ 细发丝线。星级色沿用 PRTS 习惯。
 */
object RecruitColors {
    val Bg = Color(0xFF10151C)
    val Panel = Color(0xFF171D26)
    val PanelRaised = Color(0xFF232C38)
    /** 青色：选中/聚焦/主动作（Arknights UI 的选择语义色，社区提取非官方） */
    val Accent = Color(0xFF45D8F9)
    val OnAccent = Color(0xFF06222B)
    /** 信号黄：稀有标签/高资提醒/装饰微标 */
    val Rare = Color(0xFFFFD800)
    val TextMain = Color(0xFFF2F4F7)
    val TextDim = Color(0xFFB8C4D2)
    val TextFaint = Color(0xFF8C9CAD)
    val Border = Color(0xFF3A4757)
    val Hairline = Color(0xFF2C3745)
    val Warn = Color(0xFFE08E45)
    val Locked = Color(0xFF46C97A)
    // PRTS 稀有度色板（社区提取）
    val Star6 = Color(0xFFFFA45B)
    val Star5 = Color(0xFFFFDA89)
    val Star4 = Color(0xFFC9A2FF)
    val Star3 = Color(0xFF82C5F5)
    val Star2 = Color(0xFFD3DC35)
    val Star1 = Color(0xFFBABABA)

    fun starColor(rarity: Int): Color = when (rarity) {
        6 -> Star6
        5 -> Star5
        4 -> Star4
        3 -> Star3
        2 -> Star2
        else -> Star1
    }
}

/** Rajdhani（OFL，已子集化为拉丁）：英文微标/时长/组数等技术数字 */
object RecruitFonts {
    val Tech = FontFamily(
        Font(R.font.rajdhani_semibold, FontWeight.SemiBold),
        Font(R.font.rajdhani_bold, FontWeight.Bold),
    )
}

/** 切角形：Arknights 标志性的削角（而非圆角） */
object RecruitShapes {
    val Chip = CutCornerShape(topStart = 4.dp, bottomEnd = 4.dp)
    val Card = CutCornerShape(topStart = 8.dp)
    val Button = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp)
}

/** 英文/数字微标：等宽 + 大写 + 宽字距，做「技术感」装饰信息 */
@Composable
fun MicroLabel(
    text: String,
    color: Color = RecruitColors.TextDim,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        color = color,
        fontSize = 10.sp,
        fontFamily = RecruitFonts.Tech,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        maxLines = 1,
        modifier = modifier,
    )
}

/** 菱形状态点（旋转 45° 的方块），替代圆形指示灯 */
@Composable
fun DiamondDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .graphicsLayer { rotationZ = 45f }
            .background(color),
    )
}

@Composable
internal fun TechHairline() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(RecruitColors.Hairline))
}

/**
 * 主界面：取景条预览 + 状态牌 + 快门/手电/导入 + 结果面板。
 * 纯展示层，全部回调外抛给 MainActivity。
 *
 * 布局骨架：Column(预览 weight1 / 控制条 / 结果面板)，
 * 根 Box 之上再叠展开面板 —— 预览始终保持组合，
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
    // 展开面板时返回键先收面板，而不是退出应用
    BackHandler(enabled = expanded) { state.panelExpanded.value = false }
    BoxWithConstraints(Modifier.fillMaxSize().background(RecruitColors.Bg)) {
        // 面板不随识别状态伸缩，避免相机重排；紧凑屏和长屏按各自可用高度分配。
        val panelHeight = minOf(maxHeight * 0.48f, (maxHeight - 270.dp).coerceAtLeast(maxHeight * 0.36f), 430.dp)
        Column(Modifier.fillMaxSize()) {
            // ---- 取景条预览区 ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (cameraGranted) {
                    val band = com.arkrecruit.vision.CameraBandPipeline.BandSpec.DEFAULT
                    val bandW = band.right - band.left
                    val bandH = band.bottom - band.top
                    // 取景条：容器宽高比 = 内容宽高比 × 取景带占比。
                    // BandCropPreviewView 把整幅预览等比放大并负偏移，只露出
                    // 取景带内的区域 —— 屏幕上看到的就是快门将裁下的那条带子。
                    val stripAspect = (previewAspect * bandW / bandH).coerceAtLeast(0.1f)
                    Column(modifier = Modifier.fillMaxSize()) {
                        // 状态占剩余宽度，长错误信息不遮挡重扫按钮。
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusPlate(state, Modifier.weight(1f))
                            TextButton(onClick = onResetLive, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text("重新识别", color = RecruitColors.Accent, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            // 提示文字的高度随 fontScale 与换行变化，固定 dp 预留
                            // 在 200% 字号 + 矮屏下会把第二行裁掉（验证确认项）。
                            // 先用同一 style/宽度实测提示高度，再从可用高度里扣除。
                            val density = LocalDensity.current
                            val textMeasurer = rememberTextMeasurer()
                            val hintText = if (maxHeight < 160.dp) "对齐标签，停稳识别" else "对齐两行标签，停稳后自动识别"
                            val hintStyle = remember {
                                TextStyle(
                                    color = RecruitColors.TextDim,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                            val hintMaxWidth = (maxWidth - 34.dp).coerceAtLeast(1.dp)
                            val hintLayout = textMeasurer.measure(
                                text = AnnotatedString(hintText),
                                style = hintStyle,
                                constraints = Constraints(
                                    maxWidth = with(density) { hintMaxWidth.roundToPx() },
                                ),
                            )
                            val hintHeight = with(density) { hintLayout.size.height.toDp() }
                            // 矮屏配合大字号时优先保留取景面积，不能只剩一个几像素的框。
                            val showHint = maxHeight >= hintHeight + 8.dp + 90.dp
                            val maxStripW = (maxWidth - 24.dp).coerceAtLeast(1.dp)
                            val maxStripH = if (showHint) maxHeight - hintHeight - 8.dp else maxHeight
                            var stripW = maxStripW
                            if (stripW / stripAspect > maxStripH) {
                                stripW = maxStripH * stripAspect
                            }
                            val stripH = stripW / stripAspect
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(modifier = Modifier.width(stripW).height(stripH).clipToBounds()) {
                                    AndroidView(
                                        factory = { ctx ->
                                            BandCropPreviewView(ctx).apply {
                                                setBand(band.left, band.top, band.right, band.bottom)
                                            }.also { onPreviewView(it.previewView) }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    LiveDetectionOverlay(
                                        quads = state.liveQuads.value,
                                        locked = state.liveLocked.value,
                                        bandLeft = band.left,
                                        bandTop = band.top,
                                        bandRight = band.right,
                                        bandBottom = band.bottom,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    StripFrameOverlay(Modifier.fillMaxSize())
                                }
                                if (showHint) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(Modifier.widthIn(max = maxStripW), verticalAlignment = Alignment.CenterVertically) {
                                        DiamondDot(RecruitColors.Accent, Modifier.size(4.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(hintText, style = hintStyle)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MicroLabel("CAMERA ACCESS", color = RecruitColors.Accent.copy(alpha = 0.7f))
                        Spacer(Modifier.height(8.dp))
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
                            shape = RecruitShapes.Button,
                            colors = ButtonDefaults.buttonColors(containerColor = RecruitColors.Accent),
                        ) {
                            Text("授权相机", color = RecruitColors.OnAccent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 四个同宽操作位，快门不再随两侧文案宽度偏移。
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CameraTool(CameraAction.Gallery, Modifier.weight(1f), onClick = onOpenGallery)
                CameraTool(CameraAction.Manual, Modifier.weight(1f), onClick = onOpenManual)
                ShutterButton(
                    enabled = cameraGranted && !state.analyzing.value,
                    analyzing = state.analyzing.value,
                    done = state.liveProgressDone.value,
                    total = state.liveProgressTotal.value,
                    onClick = onShutter,
                )
                CameraTool(CameraAction.Torch, Modifier.weight(1f), enabled = cameraGranted,
                    active = torchOn, onClick = onTorchToggle)
                CameraTool(CameraAction.Export, Modifier.weight(1f), onClick = onExportLog)
            }
            TechHairline()

            // ---- 结果面板（收起态）----
            ResultPanel(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(panelHeight)
                    .background(RecruitColors.Panel),
                onCorrect = onCorrect,
                expanded = false,
            )
        }

        // 展开面板：覆盖层 + 滑入动画（预览保持组合）
        AnimatedVisibility(
            visible = expanded,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        ) {
            ResultPanel(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .background(RecruitColors.Panel)
                    .pointerInput(Unit) {
                        // 展开层留白也参与命中，避免点到背后的相机操作。
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    },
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
 * 实时检测框 overlay（M4）：四边形坐标是整幅预览的归一化坐标，
 * 容器只显示取景带 —— 按 (q - band) / bandSize 映射到容器坐标。
 * Canvas/drawBehind 默认不按节点边界裁剪，必须显式 clipToBounds()，
 * 否则带外 quad 会画到取景条外的空白区（验证 workflow 确认项）。
 * 未锁定时琥珀呼吸色，锁定后亮绿实心。
 */
@Composable
fun LiveDetectionOverlay(
    quads: List<FloatArray>,
    locked: Boolean,
    modifier: Modifier = Modifier,
    bandLeft: Float = 0f,
    bandTop: Float = 0f,
    bandRight: Float = 1f,
    bandBottom: Float = 1f,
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
    val color = if (locked) RecruitColors.Locked else RecruitColors.Accent.copy(alpha = pulse)
    val bw = (bandRight - bandLeft).coerceAtLeast(1e-4f)
    val bh = (bandBottom - bandTop).coerceAtLeast(1e-4f)
    Canvas(modifier = modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        for (q in quads) {
            fun nx(v: Float) = (v - bandLeft) / bw * w
            fun ny(v: Float) = (v - bandTop) / bh * h
            val path = Path().apply {
                moveTo(nx(q[0]), ny(q[1]))
                lineTo(nx(q[2]), ny(q[3]))
                lineTo(nx(q[4]), ny(q[5]))
                lineTo(nx(q[6]), ny(q[7]))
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
 * 取景条外框：容器边界就是取景边界（画面已被 BandCropPreviewView 裁到带内），
 * 细边框 + 四角角标 + 一条极淡中线提示标签分两行。
 * 位置契约不变：归一化带与 CameraBandPipeline.BandSpec.DEFAULT 一致，
 * 拍照后按同一矩形裁切 —— 所见即所得。
 */
@Composable
private fun StripFrameOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier.clipToBounds()) {
        if (size.minDimension < 5.dp.toPx()) return@Canvas
        val accent = RecruitColors.Accent
        val inset = 2.dp.toPx()
        drawRect(
            color = RecruitColors.Border.copy(alpha = 0.9f),
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2f, size.height - inset * 2f),
            style = Stroke(1.dp.toPx()),
        )
        drawLine(
            color = RecruitColors.TextFaint.copy(alpha = 0.2f),
            start = Offset(inset, size.height / 2f),
            end = Offset(size.width - inset, size.height / 2f),
            strokeWidth = 1.dp.toPx(),
        )
        // 四角实心角标（方头，贴合切角语言）
        val len = 16.dp.toPx()
        val cornerW = 3.dp.toPx()
        val corner = accent.copy(alpha = 0.85f)
        fun bracket(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(corner, Offset(x, y + dy * len), Offset(x, y), cornerW, cap = StrokeCap.Butt)
            drawLine(corner, Offset(x, y), Offset(x + dx * len, y), cornerW, cap = StrokeCap.Butt)
        }
        bracket(inset, inset, 1f, 1f)
        bracket(size.width - inset, inset, -1f, 1f)
        bracket(inset, size.height - inset, 1f, -1f)
        bracket(size.width - inset, size.height - inset, -1f, -1f)
    }
}

/** 菱形状态点与校验进度；长提示最多两行，不挤占重扫操作。 */
@Composable
private fun StatusPlate(state: RecruitState, modifier: Modifier = Modifier) {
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
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                analyzing -> CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    color = RecruitColors.Accent,
                    strokeWidth = 1.8.dp,
                )
                locked -> DiamondDot(RecruitColors.Locked, Modifier.size(7.dp))
                else -> DiamondDot(RecruitColors.Accent.copy(alpha = dotAlpha), Modifier.size(7.dp))
            }
            Spacer(Modifier.width(8.dp))
            // Crossfade 只随语义模式切换；locked 模式下的票数增长直接改文字，
            // 不对每个 OCR 票数做整行淡入淡出
            val mode = when {
                analyzing -> 0
                locked -> 1
                else -> 2
            }
            Crossfade(targetState = mode, label = "statusMode") { m ->
                Text(
                    text = when (m) {
                        0 -> "识别中…"
                        1 -> if (done > 0) "已锁定 · 校验 $done/$total" else "已锁定"
                        else -> state.statusLine.value
                    },
                    color = RecruitColors.TextMain,
                    fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!analyzing && done in 1 until total) {
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(3.dp)
                    .background(RecruitColors.Border),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(done.toFloat() / total)
                        .background(RecruitColors.Accent),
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
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        label = "shutterPress",
    )
    Box(
        modifier = Modifier
            .size(72.dp)
            .scale(pressScale)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.dp.toPx()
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
                        color = RecruitColors.Accent,
                        startAngle = -90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                done in 1 until total -> drawArc(
                    color = RecruitColors.Accent,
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
                .padding(8.dp)
                .fillMaxSize(),
        ) {
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
                enabled = enabled,
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RecruitColors.Accent,
                    disabledContainerColor = RecruitColors.Border,
                ),
                modifier = Modifier.fillMaxSize().semantics { contentDescription = "拍照识别" },
            ) {
                // 与取景框四角呼应，区别于普通的圆形操作按钮。
                Canvas(Modifier.size(24.dp)) {
                    val ink = if (enabled) RecruitColors.OnAccent else RecruitColors.TextDim
                    val w = 2.dp.toPx()
                    drawCircle(ink, size.minDimension * 0.21f, style = Stroke(w))
                    repeat(4) { i ->
                        rotate(i * 90f) {
                            val corner = Offset(w, w)
                            drawLine(ink, corner, Offset(size.width * 0.32f, w), w, StrokeCap.Round)
                            drawLine(ink, corner, Offset(w, size.height * 0.32f), w, StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 结果面板
// ---------------------------------------------------------------------------

/**
 * 结果面板：收起态在页面底部（可滚动），展开态全屏（固定顶栏 + LazyColumn 内容）。
 * 按标签保留时的最低星级分节，组合内干员卡片按自身星级着色、高星在前。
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

@Composable
private fun ExpandedTopBar(state: RecruitState) {
    Row(
        Modifier.fillMaxWidth().background(RecruitColors.Bg).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("公招推荐", color = RecruitColors.TextMain, fontSize = 19.sp, lineHeight = 25.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        Text("${state.topCombos.size} 组", Modifier.weight(1f), color = RecruitColors.TextDim,
            fontSize = 13.sp, lineHeight = 18.sp)
        TextButton(onClick = { state.panelExpanded.value = false }, contentPadding = PaddingValues(0.dp)) {
            Text("收起 ▾", color = RecruitColors.Accent, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultList(
    state: RecruitState,
    modifier: Modifier,
    onCorrect: () -> Unit,
    expanded: Boolean,
) {
    val listState = rememberLazyListState()
    // 新一轮识别落地时回到顶部，避免用户停留在上一组结果的滚动位置
    LaunchedEffect(state.recognizedTags.value, state.passPath.value, state.elapsedMs.value) {
        if (state.recognizedTags.value.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.recognizedTags.value.isNotEmpty()) {
            item(key = "header") {
                PanelHeader(state = state, onCorrect = onCorrect, expanded = expanded)
            }
        }
        val combos = state.topCombos
        if (combos.isNotEmpty()) {
            val classes = state.classOf
            // 缺少高资的六星匹配只能作说明，单独放在可用组合之后。
            val groups = combos.groupBy { if (it.requiresTopSenior) null else it.guaranteed }
                .toSortedMap(compareByDescending<Int?> { it })
            groups.forEach { (rarity, list) ->
                if (expanded) {
                    // 展开态吸顶：滚动长组合列表时始终知道当前在哪一节
                    stickyHeader(key = "sec-$rarity") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(RecruitColors.Panel)
                                .padding(vertical = 3.dp),
                        ) {
                            RarityHeader(rarity = rarity, count = list.size, starOf = state::starOf)
                        }
                    }
                } else {
                    item(key = "sec-$rarity") {
                        RarityHeader(rarity = rarity, count = list.size, starOf = state::starOf)
                    }
                }
                items(list, key = { combo -> "combo-" + combo.tags.joinToString("|") }) { combo ->
                    PrtsComboBlock(
                        combo = combo,
                        starOf = state::starOf,
                        classes = classes,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            item(key = "foot") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DiamondDot(RecruitColors.TextDim.copy(alpha = 0.5f), Modifier.size(4.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "组合星级以标签保留为前提，时长决定最低星级。",
                        color = RecruitColors.TextDim,
                        fontSize = 11.sp,
                    )
                }
            }
        } else if (state.noComboMessage.value != null) {
            item(key = "nomsg") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(RecruitColors.Warn.copy(alpha = 0.08f), RecruitShapes.Chip)
                        .border(1.dp, RecruitColors.Warn.copy(alpha = 0.4f), RecruitShapes.Chip)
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

/** 先核对标签，再看推荐；折行时操作入口保持可见。 */
@Composable
private fun PanelHeader(state: RecruitState, onCorrect: () -> Unit, expanded: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val largeText = LocalDensity.current.fontScale >= 1.3f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 矮屏大字时收起态只用一行，给速览保留空间。展开后所有标签自动折行。
            val tagArea = if (largeText && !expanded) Modifier.horizontalScroll(rememberScrollState()) else Modifier
            FlowRow(
                Modifier.weight(1f).then(tagArea),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.recognizedTags.value.take(5).forEach { tag ->
                    TagChip(tag, state.singleTagFloor[tag] ?: 0)
                }
            }
            if (state.analyzing.value) {
                CircularProgressIndicator(Modifier.size(16.dp), color = RecruitColors.Accent, strokeWidth = 2.dp)
            }
            TextButton(onClick = onCorrect, contentPadding = PaddingValues(0.dp)) {
                Text("修正", color = RecruitColors.Accent, fontSize = 13.sp,
                    modifier = Modifier.semantics { contentDescription = "修正标签" })
            }
            if (!expanded) {
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = { state.panelExpanded.value = true }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (largeText) "展开" else "展开 ▴", color = RecruitColors.Accent, fontSize = 13.sp)
                }
            }
        }
        if (state.uncertain.value) {
            Text("标签可能有遗漏或误识别，请先核对", color = RecruitColors.Warn,
                fontSize = 12.sp, lineHeight = 17.sp)
        }
        state.panelVerdict.value?.let { VerdictCard(it, Modifier.fillMaxWidth()) }
        if (expanded && state.passPath.value.isNotEmpty() && state.passPath.value != "manual") {
            Text("${state.passPath.value} · ${state.formatElapsed()}", color = RecruitColors.TextDim,
                fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TagChip(tag: String, floor: Int) {
    Row(
        Modifier.background(RecruitColors.PanelRaised, RecruitShapes.Chip)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (floor >= 4) {
            DiamondDot(RecruitColors.starColor(floor), Modifier.size(5.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(tag, color = RecruitColors.TextMain, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** 这里按标签保留时的星级分组，不把有掉签风险的组合写作「保底」。 */
@Composable
private fun RarityHeader(rarity: Int?, count: Int, starOf: (Int) -> String) {
    val color = rarity?.let(RecruitColors::starColor) ?: RecruitColors.TextDim
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(rarity?.let(starOf) ?: "需高资", color = color, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
        if (rarity != null) Text("组合", color = RecruitColors.TextDim, fontSize = 12.sp, lineHeight = 16.sp)
        Spacer(Modifier.weight(1f).height(1.dp).background(color.copy(alpha = 0.25f)))
        Text("$count 组", color = RecruitColors.TextDim, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun PrtsComboBlock(
    combo: RecruitState.ComboView,
    starOf: (Int) -> String,
    classes: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    val accent = RecruitColors.starColor(combo.guaranteed)
    Column(
        modifier.fillMaxWidth().background(RecruitColors.PanelRaised, RecruitShapes.Card).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(combo.tags.joinToString(" + "), Modifier.weight(1f).padding(end = 8.dp),
                color = RecruitColors.TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp)
            if (!combo.requiresTopSenior) RecruitTime(combo.time, accent)
        }
        val condition = when {
            combo.requiresTopSenior -> "仅匹配到 6★，不选高级资深干员无法招募"
            combo.isSeniorLock -> "资深锁定 ${starOf(combo.guaranteed)}"
            combo.supportMech -> "仅 1:00–3:50 可招募"
            combo.wastedOnLongRun -> "7:40 起无法招到"
            combo.guaranteed > combo.timeFloor -> "标签保留 ${starRange(combo.guaranteed, combo.ceiling)} · 时长保底 ${starOf(combo.timeFloor)}"
            else -> "时长保底 ${starOf(combo.timeFloor)} · 最高 ${starOf(combo.ceiling)}"
        }
        Text(if (combo.requiresTopSenior) condition else "$condition · ${combo.countText}",
            color = RecruitColors.TextDim, fontSize = 12.sp, lineHeight = 17.sp)
        OperatorCardFlow(combo, classes)
    }
}

/** 唯一候选改用横排，其他情况按实际宽度均分头像列，保留原有星级和姓名顺序。 */
@Composable
private fun OperatorCardFlow(combo: RecruitState.ComboView, classes: Map<String, String>) {
    val ops = remember(combo.members) { combo.members.flatMap { (r, names) -> names.map { r to it } } }
    val only = ops.singleOrNull()
    if (only != null) {
        val (rarity, name) = only
        val cls = classes[name]
        Row(verticalAlignment = Alignment.CenterVertically) {
            OperatorPortrait(rarity, name, cls, Modifier.size(50.dp), showStars = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = RecruitColors.TextMain, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                Text(listOfNotNull("★".repeat(rarity), cls).joinToString("  "), color = RecruitColors.starColor(rarity),
                    fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minWidth = with(LocalDensity.current) { 10.sp.toDp() * 5 }.coerceAtLeast(54.dp)
        val perRow = ((maxWidth + 6.dp) / (minWidth + 6.dp)).toInt().coerceAtLeast(1)
        val cardWidth = (maxWidth - 6.dp * (perRow - 1)) / perRow
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            ops.chunked(perRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (rarity, name) ->
                        Column(Modifier.width(cardWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                            OperatorPortrait(rarity, name, classes[name], Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(name, color = RecruitColors.TextMain, fontSize = 10.sp, lineHeight = 14.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OperatorPortrait(
    rarity: Int,
    name: String,
    cls: String?,
    modifier: Modifier,
    showStars: Boolean = true,
) {
    val color = RecruitColors.starColor(rarity)
    val context = LocalContext.current
    val avatar = remember(name) { Avatars.bitmap(context, name) }
    val classIcon = remember(cls) { ClassIcons.bitmap(context, cls) }
    Box(modifier.clip(RecruitShapes.Chip).background(RecruitColors.Bg)) {
        if (avatar != null) {
            Image(avatar, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(name.take(1), color = color, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
        }
        if (showStars) {
            Text("$rarity★", color = color, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).background(Color(0xDE10151C), CutCornerShape(bottomStart = 4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp))
        }
        if (cls != null) {
            Box(
                Modifier.align(Alignment.BottomStart).padding(bottom = 2.dp).size(18.dp)
                    .background(Color(0xD010151C), CutCornerShape(topEnd = 4.dp)).padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (classIcon != null) {
                    Image(classIcon, contentDescription = cls, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    Text(cls.take(1), color = RecruitColors.TextMain, fontSize = 8.sp, lineHeight = 10.sp)
                }
            }
        }
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(color))
    }
}

@Composable
private fun EmptyState(state: RecruitState) {
    val error = state.dataError.value
    if (error != null) {
        Text(error, color = RecruitColors.Warn, fontSize = 13.sp)
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MicroLabel("RECRUITMENT", color = RecruitColors.Accent)
        Text("公招推荐", color = RecruitColors.TextMain, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("识别或手动选择标签后，这里会显示推荐组合、招募时长和候选干员。",
            color = RecruitColors.TextDim, fontSize = 14.sp, lineHeight = 22.sp)
        TechHairline()
        Text(state.dataInfo.value, color = RecruitColors.TextDim, fontSize = 12.sp, lineHeight = 17.sp)
        Text("仅在本机识别，不上传图片", color = RecruitColors.TextFaint, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
