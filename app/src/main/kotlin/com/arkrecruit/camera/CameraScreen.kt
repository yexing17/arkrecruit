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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * 近黑底 + 信号黄高亮 + 切角（cut corner）+ 斜切强调条 + 菱形状态点 +
 * 等宽数字/英文微标（mono micro-label）+ 细发丝线。星级色沿用 PRTS 习惯。
 */
object RecruitColors {
    val Bg = Color(0xFF17191E)
    val Panel = Color(0xFF1F2227)
    val PanelRaised = Color(0xFF2A2E34)
    /** 青色：选中/聚焦/主动作（Arknights UI 的选择语义色，社区提取非官方） */
    val Accent = Color(0xFF18D1FF)
    val OnAccent = Color(0xFF06222B)
    /** 信号黄：稀有标签/高资提醒/装饰微标 */
    val Rare = Color(0xFFFFD800)
    val OnRare = Color(0xFF1A1C20)
    val TextMain = Color(0xFFF2F4F7)
    val TextDim = Color(0xFFAEB6BF)
    val TextFaint = Color(0xFF848B95)
    val Border = Color(0xFF3F4349)
    val Hairline = Color(0xFF30353C)
    val Warn = Color(0xFFE08E45)
    val Locked = Color(0xFF46C97A)
    // PRTS 稀有度色板（社区提取）
    val Star6 = Color(0xFFFF9433)
    val Star5 = Color(0xFFEFD691)
    val Star4 = Color(0xFFBF96ED)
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
    val Plate = CutCornerShape(topStart = 7.dp, bottomEnd = 7.dp)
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

/** 斜切强调条（平行四边形）：星级分节/标题的左侧识别符 */
@Composable
fun SlashAccent(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val skew = size.height * 0.45f
        val p = Path().apply {
            moveTo(skew, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - skew, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(p, color)
    }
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

/** 细发丝线：可带一小段高亮起笔，避免大面色块分割 */
@Composable
fun TechHairline(color: Color = RecruitColors.Hairline, accent: Color? = null) {
    Row(modifier = Modifier.fillMaxWidth()) {
        if (accent != null) {
            Box(
                Modifier
                    .width(28.dp)
                    .height(1.dp)
                    .background(accent),
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(color),
        )
    }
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
                        // 状态牌/重新识别占正常布局流的一行：无论屏幕多矮，
                        // 都不会绝对定位压到取景条上（矮屏确认项）
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 2.dp),
                        ) {
                            StatusPlate(
                                state = state,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 10.dp)
                                    .size(34.dp)
                                    .clip(RecruitShapes.Chip)
                                    .background(Color(0xCC0D1013))
                                    .border(1.dp, RecruitColors.Border, RecruitShapes.Chip)
                                    .clickable(onClick = onResetLive),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("↻", color = RecruitColors.Accent, fontSize = 17.sp)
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
                            val hintText = "把两行标签放进取景条 · 停稳自动识别"
                            val hintStyle = remember {
                                TextStyle(
                                    color = RecruitColors.TextDim,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                            val hintMaxWidth = (maxWidth - 10.dp).coerceAtLeast(1.dp)
                            val hintLayout = textMeasurer.measure(
                                text = AnnotatedString(hintText),
                                style = hintStyle,
                                constraints = Constraints(
                                    maxWidth = with(density) { hintMaxWidth.roundToPx() },
                                ),
                            )
                            val hintHeight = with(density) { hintLayout.size.height.toDp() }
                            // 高度也参与约束：矮屏按可用高度缩小取景条，
                            // 保证条与提示文字完整可见
                            val maxStripW = (maxWidth - 24.dp).coerceAtLeast(1.dp)
                            val maxStripH = (maxHeight - hintHeight - 8.dp).coerceAtLeast(1.dp)
                            var stripW = maxStripW
                            if (stripW / stripAspect > maxStripH) {
                                stripW = maxStripH * stripAspect
                            }
                            val stripH = stripW / stripAspect
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(modifier = Modifier.width(stripW).height(stripH)) {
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
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    DiamondDot(
                                        RecruitColors.Accent.copy(alpha = 0.7f),
                                        Modifier.size(4.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = hintText,
                                        style = hintStyle,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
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
                        color = if (torchOn) RecruitColors.Accent else RecruitColors.TextDim,
                        enabled = cameraGranted,
                        onClick = onTorchToggle,
                    )
                    MiniAction("日志导出", onClick = onExportLog)
                }
            }

            // 控制条与结果面板之间的发丝线（左端高亮起笔）
            TechHairline(accent = RecruitColors.Accent.copy(alpha = 0.6f))

            // ---- 结果面板（收起态）----
            ResultPanel(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(296.dp)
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
    Canvas(modifier) {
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

/** 状态牌：切角深色牌 + 菱形状态点 + 等宽进度，识别中转圈 */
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
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier
                .background(Color(0xE60D1013), RecruitShapes.Plate)
                .border(1.dp, RecruitColors.Border, RecruitShapes.Plate)
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 250.dp),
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
            .size(84.dp)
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
                .padding(11.dp)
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
                modifier = Modifier.fillMaxSize(),
            ) {}
        }
    }
}

/** 控制条两侧的小按钮（文字式，带触感） */
@Composable
private fun MiniAction(
    label: String,
    color: Color = RecruitColors.TextDim,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    TextButton(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        Text(
            label,
            color = if (enabled) color else color.copy(alpha = 0.35f),
            fontSize = 12.sp,
            letterSpacing = 0.5.sp,
        )
    }
}

// ---------------------------------------------------------------------------
// 结果面板
// ---------------------------------------------------------------------------

/**
 * 结果面板：收起态在页面底部（可滚动），展开态全屏（固定顶栏 + LazyColumn 内容）。
 * 按保底星级分节（斜切条 + ★ + 组数），组合内干员卡片按自身星级着色、高星在前。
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

/** 展开面板固定顶栏：英文微标 + 标题 + 组合数 + 切角收起按钮 */
@Composable
private fun ExpandedTopBar(state: RecruitState) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                MicroLabel(
                    "Recruitment · Results",
                    color = RecruitColors.Rare.copy(alpha = 0.8f),
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "公招推荐",
                        color = RecruitColors.TextMain,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${state.topCombos.size} 组",
                        color = RecruitColors.TextDim,
                        fontSize = 13.sp,
                        fontFamily = RecruitFonts.Tech,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RecruitShapes.Chip)
                    .border(1.dp, RecruitColors.Accent.copy(alpha = 0.6f), RecruitShapes.Chip)
                    .clickable { state.panelExpanded.value = false }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("收起 ▾", color = RecruitColors.Accent, fontSize = 12.sp)
            }
        }
        TechHairline(accent = RecruitColors.Accent.copy(alpha = 0.6f))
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.recognizedTags.value.isNotEmpty()) {
            item(key = "header") {
                PanelHeader(state = state, onCorrect = onCorrect, expanded = expanded)
            }
        }
        val combos = state.topCombos
        if (combos.isNotEmpty()) {
            val classes = state.classOf
            val groups = combos.groupBy { it.guaranteed }
                .toSortedMap(compareByDescending { it })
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
                        "时长保底才是真的保底：标签可能被划掉",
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

/**
 * 结果区头部：识别标签 chips + 修正入口 + 不确定性提示。
 * chips 行可横向滚动（宽度不够时滚动查看，绝不压缩换行）；
 * 「展开」放在修正行右端，不跟 chips 抢宽度。
 */
@Composable
private fun PanelHeader(state: RecruitState, onCorrect: () -> Unit, expanded: Boolean) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.recognizedTags.value.take(5).forEach { tag ->
                    TagChip(
                        tag,
                        compact = !expanded,
                        floor = state.singleTagFloor[tag] ?: 0,
                    )
                }
            }
            if (state.analyzing.value) {
                Spacer(Modifier.width(6.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = RecruitColors.Accent,
                    strokeWidth = 2.dp,
                )
            }
        }
        // 稀有标签提醒：高资/资深在结果区顶部常驻一条信号黄提示
        val tags = state.recognizedTags.value
        val rareHint = when {
            "高级资深干员" in tags -> "高级资深干员 · 9:00 可保底 6★"
            "资深干员" in tags -> "资深干员 · 9:00 可保底 5★"
            else -> null
        }
        if (rareHint != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(RecruitColors.Rare.copy(alpha = 0.10f), RecruitShapes.Chip)
                    .border(1.dp, RecruitColors.Rare.copy(alpha = 0.35f), RecruitShapes.Chip)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                SlashAccent(RecruitColors.Rare, Modifier.width(5.dp).height(13.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    rareHint,
                    color = RecruitColors.Rare,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (state.uncertain.value) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                DiamondDot(RecruitColors.Warn, Modifier.size(4.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "识别不完整或含纠错猜测，请对照游戏画面核对",
                    color = RecruitColors.Warn,
                    fontSize = 11.sp,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onCorrect,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("修正标签", color = RecruitColors.Accent, fontSize = 12.sp)
            }
            if (state.passPath.value.isNotEmpty() && state.passPath.value != "manual") {
                // 长 passPath + 大字号曾把展开按钮挤没：文本权重化 + 单行省略
                Text(
                    "${state.passPath.value} · ${state.formatElapsed()}",
                    color = RecruitColors.TextDim,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (!expanded) {
                TextButton(
                    onClick = { state.panelExpanded.value = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("展开 ▴", color = RecruitColors.Accent, fontSize = 12.sp)
                }
            }
        }
    }
}

/** 星级分节标题：斜切色条 + ★ + 保底 + 组数，下方左段高亮的发丝线 */
@Composable
private fun RarityHeader(rarity: Int, count: Int, starOf: (Int) -> String) {
    val color = RecruitColors.starColor(rarity)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SlashAccent(color, Modifier.width(8.dp).height(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                starOf(rarity),
                color = color,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(6.dp))
            Text("保底", color = color.copy(alpha = 0.8f), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "$count",
                color = RecruitColors.TextMain,
                fontSize = 14.sp,
                fontFamily = RecruitFonts.Tech,
                fontWeight = FontWeight.Bold,
            )
            Text(" 组", color = RecruitColors.TextDim, fontSize = 10.sp)
        }
        Spacer(Modifier.height(5.dp))
        TechHairline(color = color.copy(alpha = 0.15f), accent = color.copy(alpha = 0.7f))
    }
}

/** 单个组合：切角标签 chip + 等宽数字时长徽章 + 说明 + 干员卡片网格 */
@Composable
private fun PrtsComboBlock(
    combo: RecruitState.ComboView,
    starOf: (Int) -> String,
    classes: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    val accent = RecruitColors.starColor(combo.guaranteed)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(RecruitColors.PanelRaised, RecruitShapes.Card)
            .border(
                width = 1.dp,
                color = if (combo.guaranteed >= 4) accent.copy(alpha = 0.4f) else RecruitColors.Border,
                shape = RecruitShapes.Card,
            )
            .padding(9.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            combo.tags.forEach { tag ->
                Box(
                    modifier = Modifier
                        .background(RecruitColors.Bg, RecruitShapes.Chip)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text(tag, color = RecruitColors.TextMain, fontSize = 11.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .background(accent.copy(alpha = 0.12f), RecruitShapes.Chip)
                    .border(1.dp, accent.copy(alpha = 0.45f), RecruitShapes.Chip)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    combo.time,
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = RecruitFonts.Tech,
                )
            }
        }
        Text(
            combo.summary,
            color = RecruitColors.TextDim,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        OperatorCardFlow(combo = combo, classes = classes)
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
    classes: Map<String, String>,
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
                        OperatorCard(rarity = rarity, name = name, cls = classes[name])
                    }
                }
            }
        }
    }
}

/**
 * 干员卡：128px 头像 + 顶部稀有度色条 + 星级 + 职业角标 + 底部名字牌。
 * 切角 + 高星着色（6★橙 5★黄 4★紫），低星弱化。
 */
@Composable
private fun OperatorCard(rarity: Int, name: String, cls: String?) {
    val color = RecruitColors.starColor(rarity)
    val shape = CutCornerShape(topStart = 6.dp)
    val context = LocalContext.current
    val avatar = remember(name) { Avatars.bitmap(context, name) }
    val classIcon = remember(cls) { ClassIcons.bitmap(context, cls) }
    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(shape)
            .background(RecruitColors.Bg)
            .border(
                width = 1.dp,
                color = color.copy(alpha = if (rarity >= 4) 0.8f else 0.25f),
                shape = shape,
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
                        .background(color.copy(alpha = 0.22f)),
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
            // 顶部稀有度色条
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(color)
                    .align(Alignment.TopCenter),
            )
            // 星级（顶部左，半透明底）
            Text(
                "★".repeat(rarity.coerceIn(1, 6)),
                color = color,
                fontSize = 6.5.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 2.dp)
                    .background(Color(0x99000000), CutCornerShape(bottomEnd = 3.dp))
                    .padding(horizontal = 2.dp),
            )
            // 职业标志（左下角，PRTS 干员卡习惯）：白线图标 + 半透明黑底方块；
            // 素材缺失时回退职业首字，保证信息不丢
            if (cls != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(2.dp)
                        .size(15.dp)
                        .background(Color(0x99000000), CutCornerShape(2.dp))
                        .padding(2.5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (classIcon != null) {
                        Image(
                            bitmap = classIcon,
                            contentDescription = cls,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Text(
                            cls.take(1),
                            color = RecruitColors.TextMain,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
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

/** 空态：菱形准星 + 微标 + 对准提示 */
@Composable
private fun EmptyState(state: RecruitState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 22.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(16.dp)
                .graphicsLayer { rotationZ = 45f }
                .border(1.5.dp, RecruitColors.Accent.copy(alpha = 0.5f)),
        )
        Spacer(Modifier.height(10.dp))
        MicroLabel("Align · Tags", color = RecruitColors.Accent)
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
            Spacer(Modifier.height(6.dp))
            MicroLabel("Offline · On-device", color = RecruitColors.TextDim)
        }
    }
}

@Composable
fun TagChip(tag: String, compact: Boolean = false, floor: Int = 0) {
    Box(
        modifier = Modifier
            .background(RecruitColors.PanelRaised, RecruitShapes.Chip)
            .border(1.dp, RecruitColors.Border, RecruitShapes.Chip)
            .padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 3.dp else 4.dp,
            ),
    ) {
        Text(
            tag,
            color = RecruitColors.TextMain,
            fontSize = if (compact) 11.sp else 13.sp,
            maxLines = 1,
            modifier = Modifier.padding(start = if (floor >= 4) 5.dp else 0.dp),
        )
        // PRTS 单签保底角标：左上小方块，颜色 = 单选该标签的保底星级
        if (floor >= 4) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .size(4.dp)
                    .background(RecruitColors.starColor(floor)),
            )
        }
    }
}
