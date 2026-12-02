package com.fullselfbrowsing.phone.indicator

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.fullselfbrowsing.phone.shell.FsbTokens

class OverlayBadge {
    private var acting = false
    private var view: TextView? = null
    private var windowManager: WindowManager? = null

    fun accentHex(): String = FsbTokens.overlayAccent

    fun currentHex(): String = if (acting) FsbTokens.acting else FsbTokens.overlayAccent

    fun setActing() {
        acting = true
        paint()
    }

    fun clearActing() {
        acting = false
        paint()
    }

    fun show(context: Context) {
        if (view != null) return
        val label = TextView(context)
        label.text = "Agent on"
        label.setTextColor(Color.parseColor("#${FsbTokens.overlayText}"))
        label.setBackgroundColor(Color.parseColor("#${FsbTokens.overlayPill}"))
        label.maxWidth = 248
        label.setPadding(16, 8, 16, 8)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.END
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        manager.addView(label, params)
        view = label
        windowManager = manager
        paint()
    }

    fun hide() {
        val current = view ?: return
        windowManager?.removeView(current)
        view = null
        windowManager = null
    }

    private fun paint() {
        view?.setTextColor(Color.parseColor("#${currentHex()}"))
    }
}
