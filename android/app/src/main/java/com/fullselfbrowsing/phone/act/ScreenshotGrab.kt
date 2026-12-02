package com.fullselfbrowsing.phone.act

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.util.Base64
import android.view.Display
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ScreenshotGrab {
    fun grab(service: AccessibilityService): String? {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return null
        val latch = CountDownLatch(1)
        var encoded: String? = null
        val started = try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        try {
                            encoded = encode(screenshot)
                        } finally {
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                },
            )
            true
        } catch (_: Exception) {
            false
        }
        if (!started) return null
        latch.await(3, TimeUnit.SECONDS)
        return encoded
    }

    private fun encode(screenshot: AccessibilityService.ScreenshotResult): String? {
        val buffer = screenshot.hardwareBuffer
        val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) ?: run {
            buffer.close()
            return null
        }
        buffer.close()
        val software = hardware.copy(Bitmap.Config.ARGB_8888, false) ?: hardware
        if (software !== hardware) hardware.recycle()
        val width = ScreenshotPolicy.WIDTH
        val height = ((software.height * (width.toFloat() / software.width.coerceAtLeast(1))).toInt()).coerceAtLeast(1)
        val scaled = if (software.width == width) software else Bitmap.createScaledBitmap(software, width, height, true)
        if (scaled !== software) software.recycle()
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 70, stream)
        scaled.recycle()
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
}
