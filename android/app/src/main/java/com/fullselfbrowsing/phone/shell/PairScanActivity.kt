package com.fullselfbrowsing.phone.shell

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fullselfbrowsing.phone.bridge.PairingPayload
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class PairScanActivity : ComponentActivity() {
    private val analyzerExecutor = Executors.newSingleThreadExecutor()
    private val scannerDelegate = lazy { BarcodeScanning.getClient() }
    private val scanner by scannerDelegate
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraGranted by mutableStateOf(false)
    private var scanStatus by mutableStateOf("")
    private var finishedScan = false
    private var permissionResultReceived = false
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionResultReceived = true
        if (hasWindowFocus()) awaitingCameraPermission = false
        cameraGranted = it
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        cameraGranted = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        awaitingCameraPermission = savedInstanceState?.getBoolean(CAMERA_REQUEST) == true
        permissionResultReceived = savedInstanceState?.getBoolean(CAMERA_RESULT) == true
        enableEdgeToEdge()
        setContent {
            FsbProductTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(24.dp)) {
                        Text("Scan pairing QR", style = MaterialTheme.typography.titleLarge)
                        if (cameraGranted) {
                            if (scanStatus.isNotEmpty()) Text(scanStatus)
                            AndroidView(
                                factory = { PreviewView(this@PairScanActivity).also(::bindCamera) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("The camera reads the pairing code from your computer.")
                            Button(onClick = { requestCamera() }) {
                                Text("Allow camera")
                            }
                        }
                    }
                }
            }
        }
        if (!cameraGranted && savedInstanceState == null) requestCamera()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && permissionResultReceived) awaitingCameraPermission = false
    }

    private fun requestCamera() {
        permissionResultReceived = false
        awaitingCameraPermission = true
        try {
            cameraPermission.launch(Manifest.permission.CAMERA)
        } catch (error: RuntimeException) {
            awaitingCameraPermission = false
            throw error
        }
    }

    private fun bindCamera(view: PreviewView) {
        val provider = ProcessCameraProvider.getInstance(this)
        provider.addListener({
            if (isFinishing || isDestroyed) return@addListener
            runCatching {
                val camera = provider.get()
                cameraProvider = camera
                val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analyzerExecutor) { image ->
                    val media = image.image
                    if (media == null) {
                        image.close()
                    } else {
                        scanner.process(InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees))
                            .addOnSuccessListener { codes ->
                                codes.firstNotNullOfOrNull { it.rawValue }?.let(::accept)
                            }
                            .addOnCompleteListener { image.close() }
                    }
                }
                camera.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { scanStatus = "Could not start the camera." }
        }, mainExecutor)
    }

    override fun onStart() {
        super.onStart()
        showing = true
    }

    override fun onStop() {
        showing = false
        super.onStop()
    }

    private fun accept(raw: String) {
        if (finishedScan) return
        if (!PairingPayload.parse(raw, System.currentTimeMillis()).ok) {
            scanStatus = "This pairing code is invalid or expired."
            return
        }
        finishedScan = true
        setResult(RESULT_OK, Intent().putExtra(RESULT_QR, raw))
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(CAMERA_REQUEST, awaitingCameraPermission)
        outState.putBoolean(CAMERA_RESULT, permissionResultReceived)
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) awaitingCameraPermission = false
        cameraProvider?.unbindAll()
        if (scannerDelegate.isInitialized()) scanner.close()
        analyzerExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CAMERA_RESULT = "camera-permission-result"
        private const val CAMERA_REQUEST = "requesting-camera"
        const val RESULT_QR = "fsb-pairing-code"
        @Volatile internal var awaitingCameraPermission = false
            private set
        @Volatile internal var showing = false
            private set
    }
}
