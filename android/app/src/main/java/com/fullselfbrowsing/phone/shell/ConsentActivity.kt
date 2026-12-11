package com.fullselfbrowsing.phone.shell

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fullselfbrowsing.phone.PhoneAccessibilityService
import com.fullselfbrowsing.phone.R
import com.fullselfbrowsing.phone.bridge.PairingPayload
import com.fullselfbrowsing.phone.bridge.ParsedQr
import com.fullselfbrowsing.phone.bridge.PendingPair

class ConsentActivity : ComponentActivity() {
    private var scanned by mutableStateOf<ParsedQr?>(null)
    private var pairingStatus by mutableStateOf("")
    private var serviceEnabled by mutableStateOf(false)
    private val openScanner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val raw = result.data?.getStringExtra(PairScanActivity.RESULT_QR)
            scanned = raw?.let { PairingPayload.parse(it, System.currentTimeMillis()) }?.takeIf { it.ok }
            pairingStatus = if (scanned == null) "This pairing code expired. Scan a fresh code." else ""
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            FsbProductTheme {
                val qr = scanned
                ConsentScreen(
                    agentLabel = qr?.let { ConsentCopy.labelFor(it.purpose, it.displayName) } ?: ConsentCopy.agentLabel,
                    reviewingPair = qr != null,
                    serviceEnabled = serviceEnabled,
                    pairingStatus = pairingStatus,
                    onScan = { openScanner.launch(Intent(this, PairScanActivity::class.java)) },
                    onPair = ::authorizePair,
                    onCancel = { scanned = null },
                    onResumeAgent = {
                        PhoneAccessibilityService.active?.pauseLatch?.clearFromResumeControl()
                        pairingStatus = "Agent resumed."
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        serviceEnabled = PhoneAccessibilityService.active != null
    }

    override fun onStart() {
        super.onStart()
        showing = true
    }

    override fun onStop() {
        showing = false
        super.onStop()
    }

    private fun authorizePair() {
        val qr = scanned ?: return
        scanned = null
        if (System.currentTimeMillis() > qr.exp) {
            pairingStatus = "This pairing code expired. Scan a fresh code."
            return
        }
        val service = PhoneAccessibilityService.active
        if (service == null) {
            PendingPair.save(filesDir, qr.token, qr.dial, qr.purpose, qr.displayName, qr.exp)
            pairingStatus = "Enable Full Self Browsing in Accessibility before the code expires."
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } else {
            service.pauseLatch.clearFromResumeControl()
            service.beginPair(qr.token, qr.dial, qr.purpose)
            pairingStatus = "Pairing request sent."
        }
    }

    companion object {
        @Volatile internal var showing = false
            private set
    }
}

@Composable
fun FsbProductTheme(content: @Composable () -> Unit) {
    check(!FsbTokens.dynamicColor) { "Product theme does not follow the device palette." }
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = FsbTokens.color(FsbTokens.productAccent),
            onPrimary = FsbTokens.color("ffffff"),
            background = FsbTokens.color(FsbTokens.darkBackground),
            surface = FsbTokens.color(FsbTokens.darkBackground),
            onBackground = FsbTokens.color(FsbTokens.darkText),
            onSurface = FsbTokens.color(FsbTokens.darkText),
        )
    } else {
        lightColorScheme(
            primary = FsbTokens.color(FsbTokens.productAccent),
            onPrimary = FsbTokens.color("ffffff"),
            background = FsbTokens.color(FsbTokens.lightBackground),
            surface = FsbTokens.color(FsbTokens.card),
            onBackground = FsbTokens.color(FsbTokens.lightText),
            onSurface = FsbTokens.color(FsbTokens.lightText),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun ConsentScreen(
    agentLabel: String,
    reviewingPair: Boolean,
    serviceEnabled: Boolean,
    pairingStatus: String,
    onScan: () -> Unit,
    onPair: () -> Unit,
    onCancel: () -> Unit,
    onResumeAgent: () -> Unit,
) {
    val motionScale = motionScale()
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            Text(
                text = "Full Self Browsing",
                fontFamily = wordmarkFamily(),
                fontWeight = FontWeight.Thin,
                style = MaterialTheme.typography.headlineMedium,
                color = FsbTokens.color(FsbTokens.productAccent),
            )
            Spacer(modifier = Modifier.height(if (motionScale == 0f) 12.dp else 8.dp))
            Text(
                text = agentLabel,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(16.dp))
            ConsentCard(title = "What will run", body = ConsentCopy.whatWillRun)
            ConsentCard(title = "Task", body = ConsentCopy.taskFor(agentLabel))
            ConsentCard(title = "Allowed packages", body = ConsentCopy.allowedPackages)
            ConsentCard(title = "Duration", body = ConsentCopy.duration)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = ConsentCopy.restrictedSettings,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (reviewingPair) {
                Button(onClick = onPair) { Text("Allow pairing") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            } else {
                Button(onClick = onScan) { Text("Scan pairing QR") }
                if (serviceEnabled) TextButton(onClick = onResumeAgent) { Text("Resume agent") }
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                    Text("Accessibility settings")
                }
            }
            if (pairingStatus.isNotBlank()) Text(pairingStatus)
            TextButton(onClick = { context.startActivity(Intent(context, VaultActivity::class.java)) }) {
                Text("Phone vault")
            }
        }
    }
}

@Composable
private fun ConsentCard(title: String, body: String) {
    Card(
        modifier = Modifier.padding(bottom = 12.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(FsbTokens.radiusMd.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, FsbTokens.color(FsbTokens.hairline).copy(alpha = 0.16f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = body, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun wordmarkFamily(): FontFamily {
    return FontFamily(
        Font(R.font.poppins_100, FontWeight.Thin),
        Font(R.font.poppins_900, FontWeight.Black),
    )
}

@Composable
private fun motionScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
}
