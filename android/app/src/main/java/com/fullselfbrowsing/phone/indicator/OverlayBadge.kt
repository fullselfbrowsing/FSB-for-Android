package com.fullselfbrowsing.phone.indicator

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.*
import com.fullselfbrowsing.phone.R
import android.widget.*
import com.fullselfbrowsing.phone.PhoneAccessibilityService
import com.fullselfbrowsing.phone.shell.FsbTokens
import com.fullselfbrowsing.phone.shell.HandsetState
import com.fullselfbrowsing.phone.shell.PhoneAppearance
import kotlin.math.roundToInt

class OverlayBadge {
    @Volatile private var acting = false
    @Volatile private var paused = false
    @Volatile private var message = ""
    @Volatile private var finalTone: String? = null
    private var pill: LinearLayout? = null
    private var glow: FeedbackView? = null
    private var title: TextView? = null
    private var status: TextView? = null
    private var manager: WindowManager? = null
    private var suppressed = false
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun accentHex() = FsbTokens.overlayAccent
    fun currentHex() = if (acting) FsbTokens.acting else accentHex()
    fun setActing() { acting = true; message = ""; finalTone = null; refresh() }
    fun clearActing() { acting = false; refresh() }
    fun setPaused(value: Boolean) { paused = value; refresh() }
    fun report(text: String) {
        finalTone = null
        message = text
        refresh()
    }

    fun finish(text: String, success: Boolean) {
        message = text
        finalTone = if (success) FsbTokens.done else FsbTokens.guarded
        refresh()
        pill?.postDelayed({
            if (message == text && finalTone != null) report("")
        }, if (success) 3000L else 2600L)
    }

    internal fun target(bounds: Rect?, x: Int, y: Int, tapped: Boolean) {
        val surface = glow ?: return
        surface.post { surface.mark(bounds, x, y, tapped) }
    }

    fun show(context: Context) {
        if (pill != null) return
        val wm = context.getSystemService(WindowManager::class.java)
        manager = wm
        val feedback = FeedbackView(context)
        glow = feedback
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        fun params(width: Int, height: Int, extra: Int) = WindowManager.LayoutParams(width, height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags or extra, PixelFormat.TRANSLUCENT)
        feedback.visibility = View.GONE
        feedback.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        wm.addView(feedback, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
        val body = LinearLayout(context).apply {
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(2), dp(8), dp(10))
        }
        pill = body
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(ImageView(context).apply { setImageResource(R.drawable.fsb_overlay_mark) }, body.dp(31), body.dp(19))
        row.addView(View(context).apply { setBackgroundColor(0x33ffffff) }, LinearLayout.LayoutParams(body.dp(1), body.dp(16)).apply {
            setMargins(body.dp(8), 0, body.dp(8), 0)
        })
        title = TextView(context).apply {
            setTextColor(0xff94a3b8.toInt()); textSize = 10f; typeface = Typeface.MONOSPACE; letterSpacing = .12f; maxLines = 2
        }.also { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        row.addView(Chronometer(context).apply {
            setTextColor(0xff94a3b8.toInt()); typeface = Typeface.MONOSPACE; textSize = 12f; start()
        })
        row.addView(TextView(context).apply {
            contentDescription = "Stop"; text = "■"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            setOnClickListener { context.startService(Intent(context, PhoneAccessibilityService::class.java).setAction(KillSwitch.ACTION)) }
        }, body.dp(48), body.dp(48))
        body.addView(row)
        status = TextView(context).apply { textSize = 14f; setTextColor(0xffcbd5e1.toInt()) }.also { body.addView(it) }
        val layout = params(minOf(body.dp(300), context.resources.displayMetrics.widthPixels - body.dp(24)), -2,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        layout.y = body.dp(10)
        layout.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        wm.addView(body, layout)
        prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }.also {
            PhoneAppearance.prefs(context).registerOnSharedPreferenceChangeListener(it)
        }
        refresh()
    }

    fun suppress(value: Boolean) { suppressed = value; refresh() }

    fun refresh() {
        val body = pill ?: return
        body.post {
            if (body !== pill) return@post
            val appearance = PhoneAppearance.read(body.context)
            val visible = !suppressed && HandsetState.bound.value
            val show = if (visible) View.VISIBLE else View.GONE
            val entering = visible && body.visibility != View.VISIBLE
            body.visibility = show
            if (entering && ValueAnimator.areAnimatorsEnabled()) {
                body.pivotY = if (appearance.bottom) body.height.toFloat() else 0f
                body.scaleX = .55f; body.scaleY = .55f; body.alpha = 0f
                body.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(400)
                    .setInterpolator(android.view.animation.OvershootInterpolator(.8f)).start()
            }
            val params = body.layoutParams as WindowManager.LayoutParams
            val edge = if (appearance.bottom) Gravity.BOTTOM else Gravity.TOP
            if (params.gravity != (edge or Gravity.CENTER_HORIZONTAL)) {
                params.gravity = edge or Gravity.CENTER_HORIZONTAL
                manager?.updateViewLayout(body, params)
            }
            val accent = Color.parseColor("#" + if (paused) FsbTokens.guarded else (finalTone ?: currentHex()))
            body.background = GradientDrawable().apply {
                cornerRadius = body.dp(24).toFloat(); setColor(Color.BLACK)
                setStroke(body.dp(1), Color.argb(if (acting || paused) 160 else 90, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            title?.text = HandsetState.agent.value.uppercase()
            status?.text = when { HandsetState.reconnecting.value -> "Reconnecting to terminal"; paused -> "Paused · Waiting for you"; message.isNotEmpty() -> message; acting -> "Acting on your phone"; else -> "Ready for the next action" }
            glow?.apply {
                settings = appearance; active = acting
                visibility = if (visible && !paused && (appearance.highlights || appearance.ripples)) View.VISIBLE else View.GONE
                invalidate()
            }
        }
    }

    fun hide() {
        val body = pill ?: return
        val cleanup = Runnable {
            if (pill !== body) return@Runnable
            prefListener?.let { PhoneAppearance.prefs(body.context).unregisterOnSharedPreferenceChangeListener(it) }
            manager?.removeView(body)
            glow?.let { manager?.removeView(it) }
            pill = null; title = null; status = null; glow = null; manager = null
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) cleanup.run() else body.post(cleanup)
    }
}

private fun View.dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

private class FeedbackView(context: Context) : View(context) {
    var settings = PhoneAppearance.read(context)
    var active = false
    private var target: Rect? = null
    private var point = Point()
    private var tap = false
    private var marked = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ambientWidths = intArrayOf(24, 12, 6)
    private val track = Path()
    private val measure = PathMeasure()
    private val bead = Path()
    private val origin = IntArray(2)
    private var lastFrame = 0L
    private var phase = 0f

    fun mark(bounds: Rect?, x: Int, y: Int, tapped: Boolean) {
        target = bounds; point.set(x, y); tap = tapped; marked = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val animate = ValueAnimator.areAnimatorsEnabled()
        val age = now - marked
        val radius = dp(36).toFloat()
        paint.strokeWidth = dp(2).toFloat()
        paint.color = if (active) 0xffff6600.toInt() else 0xffff8c00.toInt()
        if (settings.highlights) {
            track.reset()
            track.addRoundRect(2f, 2f, width - 2f, height - 2f, radius, radius, Path.Direction.CW)
            for (width in ambientWidths) {
                paint.strokeWidth = dp(width).toFloat()
                paint.alpha = if (active) 9 else 5
                canvas.drawPath(track, paint)
            }
            paint.strokeWidth = dp(2).toFloat()
            paint.alpha = 46
            canvas.drawPath(track, paint)
            measure.setPath(track, true)
            if (animate) phase = (phase + (now - lastFrame).coerceIn(0L, 80L) / (if (active) 4000f else 6000f)) % 1f
            lastFrame = now
            val start = phase * measure.length
            val end = start + .12f * measure.length
            bead.reset()
            measure.getSegment(start, end.coerceAtMost(measure.length), bead, true)
            if (end > measure.length) measure.getSegment(0f, end - measure.length, bead, true)
            paint.alpha = 230
            canvas.drawPath(bead, paint)
        }
        if (age < 850) {
            getLocationOnScreen(origin)
            canvas.save()
            canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
            paint.alpha = if (animate) (255 * (1 - age / 850f)).toInt() else 255
            if (settings.highlights) target?.let { canvas.drawRoundRect(RectF(it), dp(12).toFloat(), dp(12).toFloat(), paint) }
            if (tap && settings.ripples) canvas.drawCircle(point.x.toFloat(), point.y.toFloat(),
                dp(12) * (if (animate) 1 + age / 600f else 1f), paint)
            canvas.restore()
        }
        if (animate && (settings.highlights || age < 850)) postInvalidateOnAnimation()
        else if (age < 850) postInvalidateDelayed(850 - age)
    }
}
