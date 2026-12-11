package com.fullselfbrowsing.phone.shell

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fullselfbrowsing.phone.R

class ConsentActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LABEL = "agentLabel"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FsbProductTheme {
                ConsentScreen(intent.getStringExtra(EXTRA_LABEL) ?: ConsentCopy.agentLabel)
            }
        }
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
fun ConsentScreen(agentLabel: String = ConsentCopy.agentLabel) {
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
