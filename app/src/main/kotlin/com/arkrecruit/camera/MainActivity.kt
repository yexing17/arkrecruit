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
import com.arkrecruit.vision.OcrEngine
import com.arkrecruit.vision.RecruitImagePipeline
import com.arkrecruit.vision.ScreenshotPipeline
import kotlinx.coroutines.CancellationException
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
    }

    private val state = RecruitState()
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private var ocrEngine: OcrEngine? = null
    private var cameraPipeline: RecruitImagePipeline? = null
    private var screenshotPipeline: ScreenshotPipeline? = null
    private val torchOn = mutableStateOf(false)
    private val cameraExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state.loadData(applicationContext)
        cameraPipeline = RecruitImagePipeline(state.corrector, engine())
        screenshotPipeline = ScreenshotPipeline(state.corrector, engine())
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

    private fun engine(): OcrEngine {
        return ocrEngine ?: OcrEngine().also { ocrEngine = it }
    }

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
                    )
                }
            }
        }
    }

    // ---- 相册导入 / 分享进来（M2） ----

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) {
            // 清掉 extra，避免旋转重建时重复识别
            intent.removeExtra(Intent.EXTRA_STREAM)
            runScreenshotRecognition(uri)
        }
    }

    private fun runScreenshotRecognition(uri: android.net.Uri) {
        if (state.analyzing.value) return
        state.analyzing.value = true
        state.statusLine.value = "读取图片中…"
        val pipe = screenshotPipeline ?: return
        lifecycleScope.launch {
            val started = SystemClock.elapsedRealtime()
            var safeToRecycle: android.graphics.Bitmap? = null
            try {
                val decoded = withContext(Dispatchers.Default) {
                    ImageLoader.decode(applicationContext, uri)
                }
                val bitmap = when (decoded) {
                    is ImageLoader.DecodeResult.Ok -> decoded.bitmap
                    is ImageLoader.DecodeResult.Fail -> {
                        state.analyzing.value = false
                        state.statusLine.value = "图片解码失败：${decoded.detail}"
                        return@launch
                    }
                }
                state.statusLine.value = "识别中…"
                val result = withContext(Dispatchers.Default) {
                    pipe.recognize(bitmap)
                }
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "screenshot recognize failed", e)
                state.analyzing.value = false
                state.statusLine.value = "识别失败：${e.message} —— 可改用手动输入"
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

                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture,
                )
                imageCapture = capture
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
                val tags = result.tags.map { it.tag }
                state.onRecognized(tags, result.uncertain, result.passPath, elapsed)
                if (tags.isEmpty() && result.note != null) {
                    state.statusLine.value = "${result.note} —— 可改用手动输入"
                }
            } catch (e: CancellationException) {
                // ML Kit 可能仍在 native 层读这块内存 —— 不回收，交 GC
                throw e
            } catch (e: Exception) {
                // 异常路径无法确定 native 是否仍在读图 —— 与超时同样处理：不回收，交 GC
                Log.e(TAG, "recognize failed", e)
                state.analyzing.value = false
                state.statusLine.value = "识别失败：${e.message} —— 可改用手动输入"
            } finally {
                if (safeToRecycle) bitmap.recycle()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        ocrEngine?.close()
        ocrEngine = null
    }
}
