package io.github.est716.authenticator.scanner

import android.annotation.SuppressLint
import android.util.Size
import android.widget.Button
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import io.github.est716.authenticator.R
import java.util.concurrent.Executor

internal class Scanner(
    private val host: ComponentActivity,
    private val executor: Executor,
    private val failed: () -> Unit,
    private val detected: (String) -> Unit,
) {
    private var provider: ProcessCameraProvider? = null
    private var boundInfo: CameraInfo? = null
    private val analysis = ImageAnalysis.Builder()
        .setResolutionSelector(
            ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            ).build(),
        )
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
    private val preview = Preview.Builder().build()
    private var closed = false

    @SuppressLint("MissingPermission")
    fun start(view: PreviewView, torch: Button) {
        torch.isEnabled = false
        val future = ProcessCameraProvider.getInstance(host)
        future.addListener({
            if (closed) return@addListener
            try {
                val cameras = future.get()
                provider = cameras
                preview.setSurfaceProvider(view.surfaceProvider)
                analysis.setAnalyzer(executor) { image ->
                    val text = try {
                        val plane = image.planes.first()
                        QrDecoder.decode(plane.buffer, image.width, image.height, plane.rowStride)
                    } catch (_: Exception) {
                        null
                    } finally {
                        image.close()
                    }
                    if (text != null) {
                        host.runOnUiThread {
                            if (!closed && host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                stop()
                                detected(text)
                            }
                        }
                    }
                }
                val selector = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                val camera = cameras.bindToLifecycle(host, selector, preview, analysis)
                val info = camera.cameraInfo
                boundInfo = info
                info.cameraState.observe(host) {
                    if (!closed && it.error != null) failed()
                }
                if (closed) return@addListener
                torch.isEnabled = info.hasFlashUnit()
                info.torchState.observe(host) {
                    torch.setText(if (it == TorchState.ON) R.string.entry_dark else R.string.entry_light)
                }
                torch.setOnClickListener {
                    camera.cameraControl.enableTorch(info.torchState.value != TorchState.ON)
                }
            } catch (_: Exception) {
                if (!closed) failed()
            }
        }, host.mainExecutor)
    }

    fun stop() {
        if (closed) return
        closed = true
        boundInfo?.let {
            it.cameraState.removeObservers(host)
            it.torchState.removeObservers(host)
        }
        boundInfo = null
        analysis.clearAnalyzer()
        provider?.unbind(preview, analysis)
    }
}
