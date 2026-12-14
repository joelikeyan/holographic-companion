package dev.offlineagent.automation

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.offlineagent.core.perception.Snapshot
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

object Capture {
    data class Image(val jpeg: ByteArray, val width: Int, val height: Int, val originX: Int, val originY: Int,
        val scaleX: Float, val scaleY: Float, val text: String)

    suspend fun read(service: AgentAccessibilityService, snapshot: Snapshot, ocr: Boolean): Image? {
        // Window-only capture keeps unrelated windows and notifications outside the model input.
        if (Build.VERSION.SDK_INT < 34 || snapshot.sensitive || snapshot.obscured || snapshot.keyboardVisible ||
            snapshot.windowId < 0 || !AndroidAdapters.inLab(service, snapshot)
        ) return null
        val source = withTimeoutOrNull(2_500) {
            suspendCancellableCoroutine<Bitmap?> { continuation ->
                service.takeScreenshotOfWindow(snapshot.windowId, service.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                            result.hardwareBuffer.use { buffer ->
                                if (continuation.isActive) {
                                    val copy = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                        ?.copy(Bitmap.Config.ARGB_8888, false)
                                    continuation.resume(copy)
                                }
                            }
                        }
                        override fun onFailure(errorCode: Int) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    })
            }
        } ?: return null
        try {
            val divisor = maxOf(1f, maxOf(source.width, source.height) / 720f)
            val resized = Bitmap.createScaledBitmap(source, (source.width / divisor).toInt().coerceAtLeast(1),
                (source.height / divisor).toInt().coerceAtLeast(1), true)
            try {
                val scaleX = (snapshot.bounds.right - snapshot.bounds.left).toFloat() / resized.width
                val scaleY = (snapshot.bounds.bottom - snapshot.bounds.top).toFloat() / resized.height
                val text = if (ocr) TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { recognizer ->
                    withTimeoutOrNull(2_500) {
                        val recognized = recognizer.process(InputImage.fromBitmap(resized, 0)).await()
                        recognized.textBlocks.flatMap { it.lines }.take(24).joinToString("\n") { line ->
                            val rect = line.boundingBox
                            val bounds = if (rect == null) "" else
                                " [${snapshot.bounds.left + (rect.left * scaleX).toInt()}," +
                                    "${snapshot.bounds.top + (rect.top * scaleY).toInt()}," +
                                    "${snapshot.bounds.left + (rect.right * scaleX).toInt()}," +
                                    "${snapshot.bounds.top + (rect.bottom * scaleY).toInt()}]"
                            AgentAccessibilityService.redact(line.text) + bounds
                        }
                    }.orEmpty()
                } else ""
                return Image(compress(resized), resized.width, resized.height, snapshot.bounds.left, snapshot.bounds.top,
                    scaleX, scaleY, text)
            } finally {
                if (resized !== source) resized.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    fun probeImage(): ByteArray {
        val bitmap = Bitmap.createBitmap(420, 180, Bitmap.Config.ARGB_8888)
        return try {
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText("4281", 70f, 125f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 100f
                    typeface = Typeface.DEFAULT_BOLD
                })
            }
            compress(bitmap)
        } finally { bitmap.recycle() }
    }

    private fun compress(bitmap: Bitmap) = ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it))
        it.toByteArray()
    }
}
