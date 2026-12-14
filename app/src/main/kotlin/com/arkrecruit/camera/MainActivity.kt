package com.arkrecruit.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.camera.core.ImageAnalysis
import com.arkrecruit.vision.CameraBandPipeline
import com.arkrecruit.vision.LiveRecruitAnalyzer
import com.arkrecruit.vision.OcrEngine
import com.arkrecruit.vision.ScreenshotPipeline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 主 Activity：
 *   · 相机路径（M0）：CameraX 预览 → 快门拍照 → 整帧 OCR 流水线
 *   · 相册路径（M2）：系统相册选图 / 分享到本 App 的截图 → 几何检测截图流水线
 *
 * 截图流水线（几何检测 + 逐 chip 多尺度 OCR）只用于相册导入的游戏截图；
 * 相机照片有透视和反光，固定阈值不成立，仍走整帧流水线。
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"

        /**
         * 进程级共享识别器（对齐参考项目 v2.9.2 的明确设计：进程存活期间绝不 close）。
         *
         * 为什么不能 close：协程取消并不停止已提交的 ML Kit 任务 —— native 推理
         * 仍持有 bitmap 在后台跑（这正是"宁泄漏不回收"契约存在的原因）。close()
         * 释放 native 资源与 in-flight 推理形成竞争，最坏情况是没有 Java 堆栈的
         * SIGSEGV。ML Kit 未文档化 close 时存在 in-flight 任务是安全的，
         * 参考项目因此选择永不 close（进程退出时系统回收），我们也一样。
         *
         * 进程级单例同时解决了 Activity 重建（深色模式切换等 config change）
         * 反复创建识别器的内存膨胀 —— 中文模型会话初始化每次要几百毫秒。
         */
        @Volatile
        private var sharedOcrEngine: OcrEngine? = null

        private fun sharedEngine(): OcrEngine =
            sharedOcrEngine ?: synchronized(this) {
                sharedOcrEngine ?: OcrEngine().also { sharedOcrEngine = it }
            }
    }

    private val state = RecruitState()
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private var cameraPipeline: CameraBandPipeline? = null
    private var screenshotPipeline: ScreenshotPipeline? = null
    private val torchOn = mutableStateOf(false)
    /** 预览/拍照内容的宽高比（宽/高，竖屏下 <1）。FIT_CENTER + 容器约束的所见即所得契约依赖它 */
    private val previewAspect = mutableStateOf(0.75f)
    private val cameraExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val analysisExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var liveAnalyzer: LiveRecruitAnalyzer? = null

    /** 识别进行中到来的导入请求 —— 排队而非静默丢弃（真机反馈：用户以为图没选上） */
    @Volatile
    private var pendingImport: android.net.Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogExporter.init(applicationContext)
        state.loadData(applicationContext)
                com.arkrecruit.camera.Avatars.load(applicationContext)
        cameraPipeline = CameraBandPipeline(state.corrector, engine())
        screenshotPipeline = ScreenshotPipeline(state.corrector, engine())
        com.arkrecruit.vision.DebugLog.log("boot", "data=${state.dataInfo.value.ifEmpty { state.dataError.value ?: "?" }}")
        setContent {
            RecruitApp()
        }
        // 分享到本 App 的截图（冷启动）
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun engine(): OcrEngine = sharedEngine()

    @androidx.compose.runtime.Composable
    private fun RecruitApp() {
        var cameraGranted by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            )
        }
        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted -> cameraGranted = granted }

        // 系统照片选择器（不需要存储权限）
        val pickLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) runScreenshotRecognition(uri)
        }

        MaterialTheme(colorScheme = darkColorScheme()) {
            // targetSdk 35+ 强制 edge-to-edge，状态栏/导航栏会覆盖内容，这里统一让出
            Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                if (state.manualOpen.value) {
                    ManualInputScreen(
                        state = state,
                        onBack = { state.manualOpen.value = false },
                    )
                } else {
                    CameraScreen(
                        state = state,
                        cameraGranted = cameraGranted,
                        onPreviewView = { bindCamera(it) },
                        onShutter = { capture() },
                        onTorchToggle = { toggleTorch() },
                        torchOn = torchOn.value,
                        onRequestPermission = {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onOpenManual = { state.manualOpen.value = true },
                        onOpenGallery = {
                            pickLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        onExportLog = { shareDebugLog() },
                        onCorrect = {
                            // 修正：手动输入预填已识别标签，用户只需增删错的
                            state.manualSelected.clear()
                            state.manualSelected.addAll(state.recognizedTags.value)
                            state.manualOpen.value = true
                        },
                        onResetLive = {
                            liveAnalyzer?.reset()
                            state.liveQuads.value = emptyList()
                            state.liveProgressDone.value = -1
                            state.statusLine.value = "重新扫描中…"
                        },
                        previewAspect = previewAspect.value,
                    )
                }
            }
        }
    }

    /** 上一轮识别结束后：若期间有新图排队，立即接续处理（只保留最新一张，防连点积压） */
    private fun drainPendingImport() {
        val uri = pendingImport ?: return
        pendingImport = null
        com.arkrecruit.vision.DebugLog.log("screenshot", "processing queued import uri=$uri")
        runScreenshotRecognition(uri)
    }

    // ---- 调试日志导出 ----

    private fun shareDebugLog() {
        val intent = LogExporter.buildShareIntent(applicationContext)
        if (intent == null) {
            state.statusLine.value = "还没有日志可导出"
            return
        }
        try {
            startActivity(Intent.createChooser(intent, "发送调试日志"))
            com.arkrecruit.vision.DebugLog.log("log", "用户导出了调试日志")
        } catch (e: Exception) {
            state.statusLine.value = "日志导出失败：${e.message}"
        }
    }

    // ---- 相册导入 / 分享进来（M2） ----

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        // EXTRA_STREAM 是外部输入：可能是任何 Parcelable（含其他 App 的异常/恶意构造），
        // 强转前必须类型判断 —— API 26-32 上非 Uri 直接 ClassCastException 崩溃
        val raw: Any? = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val uri = raw as? android.net.Uri
        if (uri != null) {
            // 清掉 extra，避免旋转重建时重复识别
            intent.removeExtra(Intent.EXTRA_STREAM)
            runScreenshotRecognition(uri)
        } else if (raw != null) {
            com.arkrecruit.vision.DebugLog.log("share", "EXTRA_STREAM 非 Uri: ${raw.javaClass.name}")
        }
    }

    private fun runScreenshotRecognition(uri: android.net.Uri) {
        if (state.analyzing.value) {
            pendingImport = uri
            state.statusLine.value = "正在识别上一张，完成后自动处理新图…"
            com.arkrecruit.vision.DebugLog.log("screenshot", "import queued (analyzing) uri=$uri")
            return
        }
        val pipe = screenshotPipeline ?: return
        state.analyzing.value = true
        state.statusLine.value = "读取图片中…"
        lifecycleScope.launch {
            val started = SystemClock.elapsedRealtime()
            var safeToRecycle: android.graphics.Bitmap? = null
            try {
                val decodeJob = async(Dispatchers.Default) {
                    ImageLoader.decode(applicationContext, uri)
                }
                // 看门狗：阻塞式流解码无法响应取消，用超时竞赛兜底
                val decoded = kotlinx.coroutines.withTimeoutOrNull(15_000L) { decodeJob.await() }
                if (decoded == null) {
                    com.arkrecruit.vision.DebugLog.log("decode", "TIMEOUT 15s uri=$uri —— 流可能卡在云端下载")
                    // 后台解码若最终完成：产物直接回收，不进流水线（此时结果已无主）
                    launch(Dispatchers.Default) {
                        try {
                            val late = decodeJob.await()
                            if (late is ImageLoader.DecodeResult.Ok) late.bitmap.recycle()
                        } catch (_: Throwable) {}
                    }
                    state.analyzing.value = false
                    state.statusLine.value = "读取图片超时（可能是云端照片未下载到本地）—— 请先在相册里打开一次再试"
                    drainPendingImport()
                    return@launch
                }
                val bitmap = when (decoded) {
                    is ImageLoader.DecodeResult.Ok -> decoded.bitmap
                    is ImageLoader.DecodeResult.Fail -> {
                        com.arkrecruit.vision.DebugLog.log("decode", "FAIL ${decoded.stage}: ${decoded.detail} uri=$uri")
                        state.analyzing.value = false
                        state.statusLine.value = "图片解码失败：${decoded.detail}"
                        drainPendingImport()
                        return@launch
                    }
                }
                com.arkrecruit.vision.DebugLog.log("decode", "OK ${bitmap.width}x${bitmap.height} uri=$uri")
                state.statusLine.value = "识别中…"
                val result = withContext(Dispatchers.Default) {
                    pipe.recognize(bitmap)
                }
                com.arkrecruit.vision.DebugLog.log(
                    "screenshot",
                    "done tags=${result.tags} slots=${result.slots} uncertain=${result.uncertain} " +
                        "path=${result.passPath} tainted=${result.srcMayBeInUse} note=${result.note} " +
                        "cands=${result.chipCandidates} elapsed=${SystemClock.elapsedRealtime() - started}ms",
                )
                // 流水线正常返回 = 所有已完成的 OCR 回调已结束；
                // 但若有超时且 src 可能被占用，回收权仍不在我们手里（参考 srcMayBeInUse 契约）
                if (!result.srcMayBeInUse) safeToRecycle = bitmap
                val elapsed = SystemClock.elapsedRealtime() - started
                val note = result.note
                state.onRecognized(
                    result.tags,
                    result.uncertain,
                    "screenshot:${result.passPath}",
                    elapsed,
                )
                if (note != null && result.tags.isEmpty()) {
                    state.statusLine.value = "$note —— 可改用手动输入"
                }
                drainPendingImport()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // 连 Error 一起兜（大图解码/中间位图分配 OOM）：降级为提示而非闪退
                Log.e(TAG, "screenshot recognize failed", t)
                com.arkrecruit.vision.DebugLog.log("screenshot", "CRASH-path ${t.javaClass.simpleName}: ${t.message}")
                state.analyzing.value = false
                state.statusLine.value = "识别失败：${t.javaClass.simpleName}: ${t.message} —— 可改用手动输入"
                drainPendingImport()
            } finally {
                safeToRecycle?.recycle()
            }
        }
    }

    // ---- CameraX ----

    private var boundPreviewView: PreviewView? = null

    private fun bindCamera(previewView: PreviewView) {
        if (boundPreviewView === previewView && camera != null) return
        boundPreviewView = previewView
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                provider.unbindAll()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()

                // M4 实时分析：几何检测逐帧跑（毫秒级），OCR 轮次串行（秒级）。
                // 分辨率必须显式给 1280x720 —— 默认 640x480 时 chip 只剩 ~50px 宽，
                // 放大 2 倍也才 100px，ML Kit 对这么小字的识别率直接报废。
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                androidx.camera.core.resolutionselector.ResolutionStrategy(
                                    android.util.Size(1280, 720),
                                    androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                )
                            )
                            .build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                val analyzer = LiveRecruitAnalyzer(
                    corrector = state.corrector,
                    engine = engine(),
                    scope = lifecycleScope,
                    // 实时识别只认取景带内的 5-chip 组（与预览显示一致）
                    bandLeft = CameraBandPipeline.BandSpec.DEFAULT.left,
                    bandTop = CameraBandPipeline.BandSpec.DEFAULT.top,
                    bandRight = CameraBandPipeline.BandSpec.DEFAULT.right,
                    bandBottom = CameraBandPipeline.BandSpec.DEFAULT.bottom,
                    onOverlay = { quads, locked ->
                        runOnUiThread {
                            state.liveQuads.value = quads
                            state.liveLocked.value = locked
                        }
                    },
                    onProgress = { gen, done, total ->
                        runOnUiThread {
                            if (liveAnalyzer?.currentGeneration() != gen) return@runOnUiThread
                            state.liveProgressDone.value = done
                            state.liveProgressTotal.value = total
                            if (!state.analyzing.value && done in 1 until total) {
                                state.statusLine.value = "已确认 $done/$total 个标签"
                            }
                        }
                    },
                    onResult = { gen, tags, uncertain, passPath ->
                        runOnUiThread {
                            // 代际检查（验证 workflow 确认项）：reset 之后落地的
                            // 陈旧结果不得进入新会话 —— 锁外回调+runOnUiThread 排队
                            // 让竞态窗口延到主线程消息泵，gen 比对是唯一可靠屏障
                            if (liveAnalyzer?.currentGeneration() != gen) return@runOnUiThread
                            if (!state.analyzing.value) {
                                state.onRecognized(tags, uncertain, passPath, 0L)
                            } else {
                                // 快门/相册识别进行中：活体结果丢弃，但必须复位
                                // 分析器 —— 它已进 DONE 且守望只在「连续无 5-chip」
                                // 时复位；用户原地刷新招募或移向另一界面时守望
                                // 永不触发，实时识别实质死亡（验证 workflow 确认项）
                                liveAnalyzer?.reset()
                                // 被丢弃会话的进度不能留给下一会话：
                                // reset() 不回调 onProgress，残留的 2/5 会变成
                                // 孤儿进度条/快门弧（验证 workflow 确认项）
                                state.liveQuads.value = emptyList()
                                state.liveLocked.value = false
                                state.liveProgressDone.value = -1
                            }
                        }
                    },
                )
                liveAnalyzer = analyzer
                analysis.setAnalyzer(analysisExecutor, analyzer)

                // UseCaseGroup + ViewPort（对抗性审查确认修复）：
                // Preview / ImageCapture / ImageAnalysis 是三条独立配置的流，
                // 分辨率各自协商 —— analysis 强制 16:9（传感器 4:3 中央竖裁），
                // preview 通常 4:3 全幅，两者看到的传感器区域不同，analysis 帧的
                // 归一化坐标画在 preview 容器上系统性偏移（两端最多 ~12.5% 容器高）。
                // ViewPort 强制三条流共享同一裁切矩形，归一化坐标系自此同构，
                // 同时让快门照片与取景框真正所见即所得。
                val viewPort = androidx.camera.core.ViewPort.Builder(
                    android.util.Rational(3, 4), // 旋转校正后的竖屏纵横比（4:3 传感器近原幅，裁切最少）
                    previewView.display?.rotation ?: android.view.Surface.ROTATION_0,
                ).build()
                val useCaseGroup = androidx.camera.core.UseCaseGroup.Builder()
                    .addUseCase(preview)
                    .addUseCase(capture)
                    .addUseCase(analysis)
                    .setViewPort(viewPort)
                    .build()
                var viewPortActive = false
                camera = try {
                    provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, useCaseGroup).also {
                        viewPortActive = true
                        // ViewPort 生效后可见内容固定为旋转后 3:4 竖长，
                        // 与流协商分辨率脱钩（验证 workflow 确认项：16:9 流的
                        // resolutionInfo 会给出错误的容器宽高比）
                        previewAspect.value = 0.75f
                    }
                } catch (t: Throwable) {
                    // 部分设备的裁切能力不满足 ViewPort 要求时抛异常 ——
                    // 退回独立绑定（overlay 偏移的老问题回来，但相机能用）
                    com.arkrecruit.vision.DebugLog.log("camera", "viewport bind failed, fallback: ${t.javaClass.simpleName}")
                    provider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture,
                        analysis,
                    )
                }
                imageCapture = capture
                // 竖屏下预览被旋转 90°：内容是竖长的，宽高比 = 短边/长边
                if (!viewPortActive) {
                    preview.resolutionInfo?.resolution?.let { res ->
                        val short = minOf(res.width, res.height).toFloat()
                        val long = maxOf(res.width, res.height).toFloat()
                        previewAspect.value = short / long
                        com.arkrecruit.vision.DebugLog.log("camera", "preview ${res.width}x${res.height} aspect=${previewAspect.value}")
                    }
                }
                setupTapToFocus(previewView)
            } catch (e: Exception) {
                Log.e(TAG, "camera bind failed", e)
                state.statusLine.value = "相机初始化失败：${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setupTapToFocus(previewView: PreviewView) {
        previewView.setOnTouchListener { _, event ->
            val cam = camera ?: return@setOnTouchListener false
            val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
            cam.cameraControl.startFocusAndMetering(action)
            true
        }
    }

    private fun toggleTorch() {
        val cam = camera ?: return
        val next = !torchOn.value
        cam.cameraControl.enableTorch(next)
        torchOn.value = next
    }

    // ---- 拍照 + 识别（相机路径，M0） ----

    private fun capture() {
        val capture = imageCapture ?: return
        if (state.analyzing.value) return
        state.analyzing.value = true
        state.statusLine.value = "拍照中…"

        CameraCapture.takePicture(
            imageCapture = capture,
            // JPEG 解码 + 旋转在主线程会冻结 UI 数百毫秒，放后台 executor；
            // 回调里的 runRecognition 内部自己切协程，线程安全
            executor = cameraExecutor,
            onBitmap = { bitmap -> runRecognition(bitmap) },
            onError = { msg ->
                state.analyzing.value = false
                state.statusLine.value = msg
                drainPendingImport()
            },
        )
    }

    private fun runRecognition(bitmap: android.graphics.Bitmap) {
        val pipe = cameraPipeline ?: return
        state.statusLine.value = "识别中…"
        lifecycleScope.launch {
            val started = SystemClock.elapsedRealtime()
            // 回收安全线：只有 recognize() 正常返回（= ML Kit 回调全部结束）才能 recycle。
            // 协程被取消（如识别中退出 Activity）时回调可能仍在 native 层读这块内存，
            // 此时 recycle 会 SIGSEGV —— 参考项目用真实崩溃换来的教训。
            // 取消路径干脆不回收，交给 GC（几十 MB 的代价远小于崩溃）。
            var safeToRecycle = false
            try {
                // OCR 是 CPU 密集 + native 调用，放 Default 线程池
                val result = withContext(Dispatchers.Default) {
                    pipe.recognize(bitmap)
                }
                // 正常返回 = 已完成的回调都结束了；但有超时且提交过原图时，
                // native 可能仍在读这块内存（srcMayBeInUse），回收权交给 GC
                safeToRecycle = !result.srcMayBeInUse
                val elapsed = SystemClock.elapsedRealtime() - started
                val tags = result.tags  // CameraBandPipeline 直接返回标签字符串
                com.arkrecruit.vision.DebugLog.log(
                    "camera",
                    "done tags=$tags group=${result.groupSize} uncertain=${result.uncertain} path=${result.passPath} " +
                        "thr=${result.threshold} tainted=${result.srcMayBeInUse} note=${result.note} " +
                        "cands=${result.chipCandidates} size=${bitmap.width}x${bitmap.height} elapsed=${elapsed}ms",
                )
                state.onRecognized(tags, result.uncertain, result.passPath, elapsed)
                if (tags.isEmpty() && result.note != null) {
                    state.statusLine.value = "${result.note} —— 可改用手动输入"
                }
                drainPendingImport()
            } catch (e: CancellationException) {
                // ML Kit 可能仍在 native 层读这块内存 —— 不回收，交 GC
                throw e
            } catch (t: Throwable) {
                // 异常路径无法确定 native 是否仍在读图 —— 与超时同样处理：不回收，交 GC
                // 连 Error 一起兜（OOM），降级为提示而非闪退
                Log.e(TAG, "recognize failed", t)
                com.arkrecruit.vision.DebugLog.log("camera", "CRASH-path ${t.javaClass.simpleName}: ${t.message}")
                state.analyzing.value = false
                state.statusLine.value = "识别失败：${t.javaClass.simpleName}: ${t.message} —— 可改用手动输入"
                drainPendingImport()
            } finally {
                if (safeToRecycle) bitmap.recycle()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        analysisExecutor.shutdown()
        // 注意：绝不 close 共享 OCR 引擎 —— in-flight 的 native 推理与 close 竞争会 SIGSEGV
        // （参考项目 v2.9.2 设计，见 companion object 注释）
    }
}
