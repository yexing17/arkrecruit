package com.arkrecruit.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * M0 主 Activity：权限 → CameraX 预览 → 快门拍照 → OCR 识别 → 求解展示。
 *
 * 设计取舍（M0 技术验证阶段）：
 *  · 按快门识别，不做实时抽帧（v0.2 再加多帧投票）；
 *  · 整帧 OCR + 词典纠错，不做 chip 几何检测（取景框只是视觉引导）；
 *  · 配置变化直接重建，不做状态恢复（M4 再管）。
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    private val state = RecruitState()
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private var ocrEngine: OcrEngine? = null
    private var pipeline: RecruitImagePipeline? = null
    private val torchOn = mutableStateOf(false)
    private val cameraExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state.loadData(applicationContext)
        pipeline = RecruitImagePipeline(state.corrector, engine())
        setContent {
            RecruitApp()
        }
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
                    )
                }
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

    // ---- 拍照 + 识别 ----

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
        val pipe = pipeline ?: return
        state.statusLine.value = "识别中…"
        lifecycleScope.launch {
            val started = SystemClock.elapsedRealtime()
            // 回收安全线：只有 recognize() 正常返回（= ML Kit 回调全部结束）才能 recycle。
            // 协程被取消（如识别中退出 Activity）时回调可能仍在 native 层读这块内存，
            // 此时 recycle 会 SIGSEGV —— 参考项目用真实崩溃换来的教训。
            // 取消路径干脆不回收，交给 GC（几十 MB 的代价远小于崩溃）。
            // 取消协程时 ML Kit 回调可能还在跑，绝不能回收；其余路径回调都已结束
            var safeToRecycle = false
            try {
                // OCR 是 CPU 密集 + native 调用，放 Default 线程池
                val result = withContext(Dispatchers.Default) {
                    pipe.recognize(bitmap)
                }
                safeToRecycle = true
                val elapsed = SystemClock.elapsedRealtime() - started
                val tags = result.tags.map { it.tag }
                state.onRecognized(tags, result.uncertain, result.passPath, elapsed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // ML Kit 可能仍在 native 层读这块内存 —— 不回收，交 GC
                throw e
            } catch (e: Exception) {
                // ML Kit 以失败告终 = 回调已结束，回收安全
                safeToRecycle = true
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
