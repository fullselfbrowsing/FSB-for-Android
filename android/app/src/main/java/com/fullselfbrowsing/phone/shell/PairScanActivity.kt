package com.fullselfbrowsing.phone.shell

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fullselfbrowsing.phone.PhoneAccessibilityService
import com.fullselfbrowsing.phone.bridge.PairingPayload
import com.fullselfbrowsing.phone.bridge.PendingPair
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

class PairScanActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FsbProductTheme {
                PairScanScreen(
                    onQr = { raw -> accept(raw) },
                )
            }
        }
    }

    private fun accept(raw: String) {
        val parsed = PairingPayload.parse(raw, System.currentTimeMillis())
        if (!parsed.ok) {
            Log.i(TAG, "Pairing QR rejected")
            return
        }
        val service = PhoneAccessibilityService.active
        if (service != null) {
            service.beginPair(parsed.token, parsed.dial, parsed.purpose)
        } else {
            PendingPair.save(filesDir, parsed.token, parsed.dial, parsed.purpose, parsed.displayName)
        }
        startActivity(android.content.Intent(this, ConsentActivity::class.java).putExtra(ConsentActivity.EXTRA_LABEL, ConsentCopy.labelFor(parsed.purpose, parsed.displayName)))
        Log.i(TAG, "Pairing QR accepted")
    }

    companion object {
        private const val TAG = "PairScan"
    }
}

@Composable
private fun PairScanScreen(onQr: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text(text = "Scan the terminal code", color = FsbTokens.color(FsbTokens.productAccent))
        Text(text = ConsentCopy.restrictedSettings)
        AndroidView(
            factory = { context ->
                val previewView = PreviewView(context)
                val provider = ProcessCameraProvider.getInstance(context)
                val scanner = BarcodeScanning.getClient()
                val executor = Executors.newSingleThreadExecutor()
                provider.addListener({
                    val camera = provider.get()
                    val preview = Preview.Builder().build()
                    preview.surfaceProvider = previewView.surfaceProvider
                    val analysis = ImageAnalysis.Builder().build()
                    analysis.setAnalyzer(executor) { image ->
                        val media = image.image
                        if (media != null) {
                            val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
                            scanner.process(input)
                                .addOnSuccessListener { codes ->
                                    val value = codes.firstOrNull()?.rawValue
                                    if (value != null) onQr(value)
                                }
                                .addOnCompleteListener { image.close() }
                        } else {
                            image.close()
                        }
                    }
                    camera.unbindAll()
                    camera.bindToLifecycle(
                        context as ComponentActivity,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                }, context.mainExecutor)
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
