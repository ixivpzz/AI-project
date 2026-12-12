package io.github.ixivpzz.aidiary.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.repository.PhotoOcrReader
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * On-device ML Kit Chinese/Latin OCR reader with downsampled bitmap decoding and
 * graceful offline/unavailable fallback (returns null without crashing or logging OCR text).
 */
class OcrProcessor(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxLongEdgePx: Int = DEFAULT_MAX_LONG_EDGE_PX,
    private val recognizerProvider: (() -> TextRecognizer)? = null
) : PhotoOcrReader {
    private val recognizerLock = Any()

    @Volatile
    private var cachedRecognizer: TextRecognizer? = null

    override suspend fun extractText(uri: String): String? = withContext(ioDispatcher) {
        val trimmedUri = uri.trim()
        if (trimmedUri.isEmpty()) {
            null
        } else {
            val parsedUri = Uri.parse(trimmedUri)
            val rotationDegrees = readRotationDegrees(parsedUri)
            val sampledBitmap = decodeDownsampledBitmap(parsedUri)
            sampledBitmap?.let { bitmap -> recognizeBitmapSafely(bitmap, rotationDegrees) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun recognizeBitmapSafely(bitmap: Bitmap, rotationDegrees: Int): String? = try {
        val recognizer = getOrCreateRecognizer() ?: return null
        val inputImage = InputImage.fromBitmap(bitmap, rotationDegrees)
        val visionText = recognizer.process(inputImage).await()
        visionText.text.trim().takeIf { it.isNotEmpty() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (mlKitError: MlKitException) {
        SafeLog.w(TAG, "ML Kit OCR unavailable or offline", mlKitError)
        null
    } catch (unexpected: Exception) {
        SafeLog.w(TAG, "OCR processing degraded gracefully", unexpected)
        null
    } finally {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun getOrCreateRecognizer(): TextRecognizer? {
        cachedRecognizer?.let { return it }
        return synchronized(recognizerLock) {
            cachedRecognizer ?: try {
                val created = recognizerProvider?.invoke()
                    ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                cachedRecognizer = created
                created
            } catch (mlKitError: MlKitException) {
                SafeLog.w(TAG, "ML Kit OCR client initialization failed", mlKitError)
                null
            } catch (unexpected: Exception) {
                SafeLog.w(TAG, "Unable to initialize OCR recognizer", unexpected)
                null
            }
        }
    }

    private fun readRotationDegrees(uri: Uri): Int = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> DEGREES_90
                ExifInterface.ORIENTATION_ROTATE_180 -> DEGREES_180
                ExifInterface.ORIENTATION_ROTATE_270 -> DEGREES_270
                else -> 0
            }
        } ?: 0
    } catch (_: IOException) {
        0
    } catch (_: SecurityException) {
        0
    } catch (_: IllegalArgumentException) {
        0
    }

    private fun decodeDownsampledBitmap(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            val sampleSize = computeOcrSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxLongEdgePx = maxLongEdgePx
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            }
        }
    } catch (ioError: IOException) {
        SafeLog.w(TAG, "Failed to decode image for OCR", ioError)
        null
    } catch (securityError: SecurityException) {
        SafeLog.w(TAG, "Permission denied decoding image for OCR", securityError)
        null
    } catch (argError: IllegalArgumentException) {
        SafeLog.w(TAG, "Invalid URI decoding image for OCR", argError)
        null
    } catch (oomError: OutOfMemoryError) {
        SafeLog.w(TAG, "OOM skipped during OCR decode", oomError)
        null
    }

    companion object {
        private const val TAG = "OcrProcessor"
        const val DEFAULT_MAX_LONG_EDGE_PX = 1280
        private const val DEGREES_90 = 90
        private const val DEGREES_180 = 180
        private const val DEGREES_270 = 270

        fun computeOcrSampleSize(width: Int, height: Int, maxLongEdgePx: Int = DEFAULT_MAX_LONG_EDGE_PX): Int {
            if (width <= 0 || height <= 0 || maxLongEdgePx <= 0) return 1
            val longEdge = maxOf(width, height)
            var sampleSize = 1
            while ((longEdge / sampleSize) > maxLongEdgePx) {
                sampleSize *= 2
            }
            return sampleSize
        }
    }
}
