package com.arkrecruit.camera

import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
 * M0 主界面：相机预览 + 状态条 + 快门/手电/手动输入 + 结果面板。
 * 纯展示层，全部回调外抛给 MainActivity。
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
    // 根节点用 Box：展开面板作为覆盖层浮在正常布局之上 ——
    // 预览保持组合（PreviewView 不销毁重建，相机不重绑、实时投票状态不丢），
    // 面板只是盖住它。隐藏式（if 掉预览）会触发整条相机管线重初始化。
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
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "需要相机权限才能识别公招标签\n\n本应用不联网，照片只在本地处理",
                        color = RecruitColors.TextDim,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = RecruitColors.Amber),
                    ) {
                        Text("授权相机", color = RecruitColors.Bg, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 状态条浮在预览上
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color(0xAA000000))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (state.analyzing.value) "识别中…" else state.statusLine.value,
                    color = RecruitColors.TextMain,
                    fontSize = 14.sp,
                )
            }
        }

        // ---- 控制条 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(RecruitColors.Panel)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onTorchToggle, enabled = cameraGranted) {
                    Text(
                        if (torchOn) "手电 开" else "手电 关",
                        color = if (torchOn) RecruitColors.Amber else RecruitColors.TextDim,
                        fontSize = 13.sp,
                    )
                }
                TextButton(onClick = onOpenGallery) {
                    Text("相册导入", color = RecruitColors.TextDim, fontSize = 13.sp)
                }
            }

            // 快门
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .border(3.dp, RecruitColors.Amber, CircleShape)
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Button(
                    onClick = onShutter,
                    enabled = cameraGranted && !state.analyzing.value,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RecruitColors.Amber,
                        disabledContainerColor = RecruitColors.Border,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {}
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = onOpenManual) {
                    Text("手动输入", color = RecruitColors.TextDim, fontSize = 13.sp)
                }
                TextButton(onClick = onResetLive) {
                    Text("重新识别", color = RecruitColors.TextDim, fontSize = 13.sp)
                }
                TextButton(onClick = onExportLog) {
                    Text("日志导出", color = RecruitColors.TextDim, fontSize = 13.sp)
                }
            }
        }

        // ---- 结果面板 ----
        ResultPanel(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .background(RecruitColors.Panel),
            onCorrect = onCorrect,
        )
    }

    // PRTS 式展开面板覆盖层（收起入口在面板头部）
    if (expanded) {
        ResultPanel(
            state = state,
            modifier = Modifier
                .fillMaxSize()
                .background(RecruitColors.Panel),
            onCorrect = onCorrect,
        )
    }
    }
}

/**
 * 实时检测框 overlay（M4）：归一化四边形直接画在预览容器上 ——
 * 与取景框同一坐标契约（容器==内容），无需额外映射。
 * 未锁定时琥珀色虚线感（低 alpha），锁定后亮绿实心。
 */
@Composable
fun LiveDetectionOverlay(
    quads: List<FloatArray>,
    locked: Boolean,
    modifier: Modifier = Modifier,
) {
    if (quads.isEmpty()) return
    val color = if (locked) Color(0xFF4CAF50) else Color(0x99FFB020)
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (q in quads) {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(q[0] * w, q[1] * h)
                lineTo(q[2] * w, q[3] * h)
                lineTo(q[4] * w, q[5] * h)
                lineTo(q[6] * w, q[7] * h)
                close()
            }
            drawPath(
                path = path,
                color = color,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f),
            )
        }
    }
}

/**
 * 取景框（M3）：归一化位置与 CameraBandPipeline.BandSpec.DEFAULT 严格一致 ——
 * 这里是「所见」，拍照后按同一矩形裁切是「所得」，两者必须逐像素对应。
 * 框内画两行参考线（标签 3+2 两行布局），帮用户一次对齐。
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
                .size(bandW, bandH)
                .border(2.dp, Color(0x99FFB020), RoundedCornerShape(8.dp)),
        ) {
            // 两行参考线：把带子按标签两行布局大致三分
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .align(Alignment.Center)
                    .background(Color(0x33FFB020)),
            )
            Text(
                "两行标签对齐进框",
                color = Color(0xCCFFB020),
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 3.dp),
            )
        }
    }
}

@Composable
fun ResultPanel(state: RecruitState, modifier: Modifier = Modifier, onCorrect: () -> Unit = {}) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        // ---- 头部：识别标签 + 展开/收起 + 修正 ----
        if (state.recognizedTags.value.isNotEmpty()) {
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
                        modifier = Modifier.size(18.dp),
                        color = RecruitColors.Amber,
                        strokeWidth = 2.dp,
                    )
                }
                TextButton(onClick = { state.panelExpanded.value = !state.panelExpanded.value }) {
                    Text(
                        if (state.panelExpanded.value) "收起 ▾" else "展开 ▴",
                        color = RecruitColors.Amber,
                        fontSize = 12.sp,
                    )
                }
            }
            if (state.uncertain.value) {
                Text(
                    "⚠ 识别不完整或含纠错猜测，请对照游戏画面核对",
                    color = RecruitColors.Warn,
                    fontSize = 12.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCorrect) {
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
            Spacer(Modifier.height(4.dp))
        }

        // ---- PRTS 式分组结果：按保底星级色条分节，组合内干员卡片网格 ----
        if (state.topCombos.isNotEmpty()) {
            val groups = state.topCombos.groupBy { it.guaranteed }
                .toSortedMap(compareByDescending { it })
            groups.forEach { (rarity, combos) ->
                RaritySection(rarity = rarity, combos = combos, starOf = state::starOf)
                Spacer(Modifier.height(10.dp))
            }
            Text(
                "时长保底才是真的保底：标签可能被划掉",
                color = RecruitColors.TextDim,
                fontSize = 11.sp,
            )
        } else if (state.noComboMessage.value != null) {
            Text(
                state.noComboMessage.value!!,
                color = RecruitColors.TextDim,
                fontSize = 14.sp,
            )
        } else if (state.recognizedTags.value.isEmpty()) {
            Text(
                state.dataError.value ?: state.dataInfo.value,
                color = if (state.dataError.value != null) RecruitColors.Warn else RecruitColors.TextDim,
                fontSize = 12.sp,
            )
        }
    }
}

/**
 * PRTS 式星级分节：左侧星级色条 + 「保底 N★ · M 组」标题，
 * 每个组合一行标签 chip + 干员卡片横排（高星在前、着色按自身星级）。
 */
@Composable
private fun RaritySection(
    rarity: Int,
    combos: List<RecruitState.ComboView>,
    starOf: (Int) -> String,
) {
    val color = RecruitColors.starColor(rarity)
    Row(modifier = Modifier.fillMaxWidth()) {
        // 左侧色条（PRTS 的 5★黄/4★紫分节标识）
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(22.dp)
                .background(color, RoundedCornerShape(2.dp))
                .align(Alignment.Top),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${starOf(rarity)}  保底${starOf(rarity)}",
                    color = color,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${combos.size} 组",
                    color = RecruitColors.TextDim,
                    fontSize = 12.sp,
                )
            }
            combos.forEach { combo ->
                PrtsComboBlock(combo = combo, starOf = starOf)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** 单个组合：标签 chip 行 + 推荐时长 + 干员卡片流式网格 */
@Composable
private fun PrtsComboBlock(combo: RecruitState.ComboView, starOf: (Int) -> String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RecruitColors.PanelRaised, RoundedCornerShape(8.dp))
            .border(1.dp, RecruitColors.Border, RoundedCornerShape(8.dp))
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
            Text(
                "${starOf(combo.guaranteed)}起 ${combo.time}",
                color = RecruitColors.starColor(combo.guaranteed),
                fontSize = 11.sp,
            )
        }
        Text(
            combo.summary,
            color = RecruitColors.TextDim,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 3.dp),
        )
        Spacer(Modifier.height(6.dp))
        // 干员卡片：横排流式，高星在前（members 已按星级降序分组）
        OperatorCardFlow(combo = combo)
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
private fun OperatorCardFlow(combo: RecruitState.ComboView) {
    // 扁平化：(rarity, name) 序列，保持星级降序
    val ops = combo.members.flatMap { (r, names) -> names.map { r to it } }
    // 卡片宽 52dp + 间距 6dp ≈ 58dp，一行按屏幕宽度估 ——
    // 面板宽约 360-28=332dp → 5 张/行；窄屏 4 张。用 BoxWithConstraints 精确分行
    androidx.compose.foundation.layout.BoxWithConstraints {
        val perRow = maxOf(3, ((maxWidth.value + 6) / 58).toInt())
        val rows = ops.chunked(perRow)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (rarity, name) ->
                        OperatorCard(rarity = rarity, name = name)
                    }
                }
            }
        }
    }
}

/**
 * PRTS 式干员卡：头像（或色块回退）+ 顶部星级 + 底部名字。
 * 高星着色边框（6★橙 5★黄 4★紫），低星灰蓝 —— 高星干员视觉上一眼跳出。
 */
@Composable
private fun OperatorCard(rarity: Int, name: String) {
    val color = RecruitColors.starColor(rarity)
    val context = androidx.compose.ui.platform.LocalContext.current
    val avatar = androidx.compose.runtime.remember(name) {
        Avatars.bitmap(context, name)
    }
    Column(
        modifier = Modifier
            .width(52.dp)
            .border(1.5.dp, color.copy(alpha = if (rarity >= 4) 1f else 0.4f), RoundedCornerShape(5.dp))
            .background(RecruitColors.Bg, RoundedCornerShape(5.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            if (avatar != null) {
                androidx.compose.foundation.Image(
                    bitmap = avatar,
                    contentDescription = name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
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
            // 星级条（顶部，PRTS 风格）
            Text(
                "★".repeat(rarity.coerceIn(1, 6)),
                color = color,
                fontSize = 7.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .background(Color(0x99000000))
                    .padding(horizontal = 2.dp),
            )
        }
        Text(
            name,
            color = RecruitColors.TextMain,
            fontSize = 9.sp,
            maxLines = 1,
            modifier = Modifier.padding(vertical = 2.dp),
        )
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
