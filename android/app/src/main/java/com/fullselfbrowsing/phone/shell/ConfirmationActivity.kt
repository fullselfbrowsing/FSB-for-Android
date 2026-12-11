package com.fullselfbrowsing.phone.shell

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fullselfbrowsing.phone.PhoneAccessibilityService
import com.fullselfbrowsing.phone.safety.ConfirmationGate
import java.lang.ref.WeakReference

class ConfirmationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val id = intent.getStringExtra(PROMPT_ID)
        val generation = intent.getLongExtra(GENERATION, -1L)
        val service = PhoneAccessibilityService.active
        if (id == null || service == null || ConfirmationGate.process.promptId != id ||
            service.bridge.connectionGeneration != generation
        ) {
            finish()
            return
        }
        fun answer(confirm: Boolean) {
            service.bridge.withSession(generation) { ConfirmationGate.process.resolvePrompt(id, confirm) }
            finish()
        }
        shown = WeakReference(this)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                answer(false)
            }
        })
        setContent {
            FsbProductTheme {
                ConfirmationSheet(
                    packageName = ConfirmationGate.process.pendingPackage,
                    payment = ConfirmationGate.process.pendingTool == "use_payment_method",
                    replay = ConfirmationGate.process.pendingTool == "replay_session",
                    details = ConfirmationGate.process.pendingDetails,
                    onConfirm = { answer(true) },
                    onDismiss = { answer(false) },
                )
            }
        }
    }

    override fun onDestroy() {
        if (shown?.get() === this) shown = null
        super.onDestroy()
    }

    companion object {
        internal const val PROMPT_ID = "confirmation-prompt"
        internal const val GENERATION = "connection-generation"
        @Volatile private var shown: WeakReference<ConfirmationActivity>? = null

        fun finishIfShowing() {
            val activity = shown?.get() ?: return
            activity.runOnUiThread { activity.finish() }
        }

        fun isShowing(): Boolean = shown?.get() != null
    }
}

@Composable
private fun ConfirmationSheet(
    packageName: String?,
    payment: Boolean,
    replay: Boolean,
    details: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        val title = when {
            payment -> "Fill a saved card"
            replay -> "Replay recorded actions"
            else -> "Confirm this action"
        }
        Text(text = title, color = FsbTokens.color(FsbTokens.productAccent))
        Spacer(modifier = Modifier.height(12.dp))
        Text(text = details ?: if (payment) "The agent wants to fill a card number in $packageName." else
            "The agent is waiting. This button is not a tool the agent can call.")
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onConfirm,
            colors = ButtonDefaults.buttonColors(containerColor = FsbTokens.color(FsbTokens.productAccent)),
        ) {
            Text(text = if (replay) "Replay" else "Allow")
        }
        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = onDismiss) {
            Text(text = if (replay) "Cancel" else "Dismiss")
        }
    }
}
