package com.jeff.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream

class JeffAccessibilityService : AccessibilityService() {

    private var lastPowerPressMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("honeyboard")) {
            return
        }
        if (pkg != currentPackage) {
            currentPackage = pkg
            sendBroadcast(
                Intent(JeffOverlayService.ACTION_CONTEXT_REFRESH).setPackage(packageName)
            )
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_POWER && event.action == KeyEvent.ACTION_DOWN) {
            val now = System.currentTimeMillis()
            if (now - lastPowerPressMs <= 400L) {
                lastPowerPressMs = 0L
                if (Settings.canDrawOverlays(this)) {
                    val intent = Intent(this, JeffOverlayService::class.java).apply {
                        putExtra("active_package", currentPackage)
                    }
                    ContextCompat.startForegroundService(this, intent)
                }
                return true
            }
            lastPowerPressMs = now
        }
        return super.onKeyEvent(event)
    }

    fun captureScreenBase64(callback: (String?) -> Unit) {
        if (JeffPrefs.isScreenPrivacyLocked(this) ||
            !JeffPrefs.isAppAllowed(this, currentPackage) ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        ) {
            callback(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        var scaledBitmap: Bitmap? = null
                        try {
                            hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (hwBitmap == null) {
                                callback(null)
                                return
                            }
                            softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            if (softBitmap == null) {
                                callback(null)
                                return
                            }
                            val maxW = 640
                            val targetBmp = if (softBitmap.width > maxW) {
                                val ratio = maxW.toFloat() / softBitmap.width.toFloat()
                                val targetH = (softBitmap.height * ratio).toInt().coerceAtLeast(1)
                                scaledBitmap = Bitmap.createScaledBitmap(softBitmap, maxW, targetH, true)
                                scaledBitmap
                            } else {
                                softBitmap
                            }
                            val baos = ByteArrayOutputStream()
                            targetBmp.compress(Bitmap.CompressFormat.JPEG, 55, baos)
                            callback(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                        } catch (_: Exception) {
                            callback(null)
                        } finally {
                            scaledBitmap?.recycle()
                            softBitmap?.recycle()
                            hwBitmap?.recycle()
                            buffer.close()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        callback(null)
                    }
                }
            )
        } catch (_: Exception) {
            callback(null)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: JeffAccessibilityService? = null
            private set

        @Volatile
        var currentPackage: String = "com.android.launcher"
            private set
    }
}
