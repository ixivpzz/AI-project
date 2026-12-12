package io.github.ixivpzz.aidiary.core.image

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Compresses user-selected `content://` images in memory without copying originals
 * to app-private storage, enforcing count and Base64 payload size budgets.
 */
class ImageCompressor(
    private val contentResolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ImageEncoder {
    constructor(context: Context) : this(context.contentResolver)

    override suspend fun compressForUpload(
        assets: List<SourceAsset>,
        maxCount: Int,
        maxLongEdgePx: Int,
        jpegQuality: Int,
        maxTotalPayloadBytes: Int
    ): List<CompressedImagePayload> = withContext(ioDispatcher) {
        compressInternal(
            assets = assets,
            maxCount = maxCount,
            maxLongEdgePx = maxLongEdgePx,
            jpegQuality = jpegQuality,
            maxTotalPayloadBytes = maxTotalPayloadBytes
        )
    }

    private fun compressInternal(
        assets: List<SourceAsset>,
        maxCount: Int,
        maxLongEdgePx: Int,
        jpegQuality: Int,
        maxTotalPayloadBytes: Int
    ): List<CompressedImagePayload> {
        val effectiveBudgetBytes = computeEffectiveImageBudget(maxTotalPayloadBytes)
        if (assets.isEmpty() || maxCount <= 0 || effectiveBudgetBytes <= 0) {
            return emptyList()
        }

        val prioritized = prioritizeAssets(assets)
        val steps = buildCompressionSteps(maxLongEdgePx, jpegQuality)
        var lastEncoded: List<CompressedImagePayload> = emptyList()
        var fitted: List<CompressedImagePayload>? = null

        for (step in steps) {
            val encoded = encodeCandidates(prioritized, maxCount, step)
            lastEncoded = encoded
            val totalPayloadBytes = encoded.sumOf { it.sizeBytes + DATA_URI_PREFIX_BYTES }
            val fitsWithinBudget = encoded.isEmpty() || totalPayloadBytes <= effectiveBudgetBytes
            if (fitsWithinBudget) {
                fitted = encoded
                break
            }
            SafeLog.d(
                TAG,
                "Payload over budget edge=${step.maxLongEdgePx} q=${step.jpegQuality}, retrying"
            )
        }

        return fitted ?: fitPayloadsWithinBudget(
            payloads = lastEncoded,
            maxTotalPayloadBytes = effectiveBudgetBytes
        )
    }

    private fun encodeCandidates(
        prioritizedAssets: List<SourceAsset>,
        maxCount: Int,
        step: CompressionStep
    ): List<CompressedImagePayload> {
        val payloads = mutableListOf<CompressedImagePayload>()
        for (asset in prioritizedAssets) {
            if (payloads.size >= maxCount) break
            val payload = encodeSingleAsset(asset, step)
            if (payload != null) {
                payloads += payload
            }
        }
        return payloads
    }

    private fun encodeSingleAsset(asset: SourceAsset, step: CompressionStep): CompressedImagePayload? {
        val uri = parseSafeUri(asset)
        val bounds = uri?.let { decodeBounds(it, asset.id) }
        val decoded = if (uri != null && bounds != null) {
            val sampleSize = calculateInSampleSize(
                width = bounds.first,
                height = bounds.second,
                maxLongEdge = step.maxLongEdgePx
            )
            decodeSampledBitmap(uri, sampleSize, asset.id)
        } else {
            null
        }
        val jpegBytes = if (uri != null && decoded != null) {
            val orientation = readExifOrientation(uri, asset.id)
            transformAndCompress(decoded, orientation, step)
        } else {
            null
        }
        return jpegBytes?.let { bytes ->
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            CompressedImagePayload(
                assetId = asset.id,
                base64Jpeg = base64,
                sizeBytes = base64.length
            )
        }
    }

    private fun parseSafeUri(asset: SourceAsset): Uri? = if (asset.uri.isBlank()) {
        SafeLog.w(TAG, "Skipping blank URI for asset=${asset.id}")
        null
    } else {
        try {
            Uri.parse(asset.uri)
        } catch (err: IllegalArgumentException) {
            SafeLog.w(TAG, "Skipping malformed URI asset=${asset.id}: ${err.javaClass.simpleName}")
            null
        }
    }

    private fun decodeBounds(uri: Uri, assetId: String): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        val opened = try {
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
                true
            } ?: false
        } catch (err: IOException) {
            SafeLog.w(TAG, "IO error reading bounds asset=$assetId: ${err.javaClass.simpleName}")
            false
        } catch (err: SecurityException) {
            SafeLog.w(TAG, "Permission error reading bounds asset=$assetId: ${err.javaClass.simpleName}")
            false
        }
        if (!opened) {
            SafeLog.w(TAG, "Unable to decode bounds stream for asset=$assetId")
            return null
        }
        return if (options.outWidth > 0 && options.outHeight > 0) {
            options.outWidth to options.outHeight
        } else {
            SafeLog.w(TAG, "Invalid image dimensions for asset=$assetId")
            null
        }
    }

    private fun readExifOrientation(uri: Uri, assetId: String): Int = try {
        contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (err: IOException) {
        SafeLog.d(TAG, "EXIF unavailable asset=$assetId: ${err.javaClass.simpleName}")
        ExifInterface.ORIENTATION_NORMAL
    } catch (err: SecurityException) {
        SafeLog.w(TAG, "EXIF permission denied asset=$assetId: ${err.javaClass.simpleName}")
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun decodeSampledBitmap(uri: Uri, sampleSize: Int, assetId: String): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (err: IOException) {
            SafeLog.w(TAG, "IO error decoding bitmap asset=$assetId: ${err.javaClass.simpleName}")
            null
        } catch (err: SecurityException) {
            SafeLog.w(TAG, "Permission error decoding bitmap asset=$assetId: ${err.javaClass.simpleName}")
            null
        } catch (err: OutOfMemoryError) {
            SafeLog.e(TAG, "OutOfMemory decoding bitmap asset=$assetId: ${err.javaClass.simpleName}")
            null
        }
    }

    private fun transformAndCompress(bitmap: Bitmap, orientation: Int, step: CompressionStep): ByteArray? {
        var workingBitmap = bitmap
        return try {
            val matrix = buildTransformMatrix(
                width = bitmap.width,
                height = bitmap.height,
                orientation = orientation,
                maxLongEdgePx = step.maxLongEdgePx
            )
            if (!matrix.isIdentity) {
                val transformed = Bitmap.createBitmap(
                    bitmap,
                    0,
                    0,
                    bitmap.width,
                    bitmap.height,
                    matrix,
                    true
                )
                if (transformed !== bitmap) {
                    bitmap.recycle()
                    workingBitmap = transformed
                }
            }
            ByteArrayOutputStream().use { output ->
                val ok = workingBitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    step.jpegQuality,
                    output
                )
                if (ok) output.toByteArray() else null
            }
        } catch (err: OutOfMemoryError) {
            SafeLog.e(TAG, "OutOfMemory transforming bitmap: ${err.javaClass.simpleName}")
            null
        } catch (err: IllegalArgumentException) {
            SafeLog.w(TAG, "Failed transforming bitmap: ${err.javaClass.simpleName}")
            null
        } finally {
            if (!workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun buildTransformMatrix(width: Int, height: Int, orientation: Int, maxLongEdgePx: Int): Matrix {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(DEGREES_90)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(DEGREES_180)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(DEGREES_270)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(FLIP_SCALE, IDENTITY_SCALE)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(IDENTITY_SCALE, FLIP_SCALE)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(DEGREES_90)
                matrix.postScale(FLIP_SCALE, IDENTITY_SCALE)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(DEGREES_270)
                matrix.postScale(FLIP_SCALE, IDENTITY_SCALE)
            }
        }
        val currentLongEdge = maxOf(width, height)
        if (currentLongEdge > maxLongEdgePx && maxLongEdgePx > 0) {
            val scale = maxLongEdgePx.toFloat() / currentLongEdge.toFloat()
            matrix.postScale(scale, scale)
        }
        return matrix
    }

    data class CompressionStep(val maxLongEdgePx: Int, val jpegQuality: Int)

    companion object {
        private const val TAG = "ImageCompressor"
        private const val DEGREES_90 = 90f
        private const val DEGREES_180 = 180f
        private const val DEGREES_270 = 270f
        private const val FLIP_SCALE = -1f
        private const val IDENTITY_SCALE = 1f
        private const val MIN_LONG_EDGE_PX = 320
        private const val MIN_JPEG_QUALITY = 30
        private const val MAX_JPEG_QUALITY = 100
        private const val STEP_MEDIUM_QUALITY = 65
        private const val STEP_LOW_QUALITY = 50
        private const val STEP_MEDIUM_LONG_EDGE_PX = 768
        private const val STEP_FALLBACK_LONG_EDGE_PX = 640
        private const val DATA_URI_PREFIX_BYTES = 23
        private const val JSON_ENVELOPE_RESERVE_BYTES = 32 * 1024
        private const val LARGE_BUDGET_THRESHOLD_BYTES = 128 * 1024
        private const val BASE64_INPUT_BLOCK_BYTES = 3
        private const val BASE64_OUTPUT_BLOCK_BYTES = 4
        private const val BASE64_PADDING_ROUND_UP = 2

        fun calculateInSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
            if (width <= 0 || height <= 0 || maxLongEdge <= 0) return 1
            var sampleSize = 1
            val longEdge = maxOf(width, height)
            while ((longEdge / 2) / sampleSize >= maxLongEdge) {
                sampleSize *= 2
            }
            return sampleSize
        }

        fun prioritizeAssets(assets: List<SourceAsset>): List<SourceAsset> = assets.sortedWith(
            compareByDescending<SourceAsset> { it.importance }
                .thenBy { it.takenAt ?: Long.MAX_VALUE }
                .thenBy { it.id }
        )

        fun selectPrioritizedAssets(assets: List<SourceAsset>, maxCount: Int): List<SourceAsset> = if (maxCount <= 0) {
            emptyList()
        } else {
            prioritizeAssets(assets).take(maxCount)
        }

        fun buildCompressionSteps(initialMaxLongEdgePx: Int, initialJpegQuality: Int): List<CompressionStep> {
            val clampedEdge = initialMaxLongEdgePx.coerceAtLeast(MIN_LONG_EDGE_PX)
            val clampedQuality = initialJpegQuality.coerceIn(MIN_JPEG_QUALITY, MAX_JPEG_QUALITY)
            return listOf(
                CompressionStep(clampedEdge, clampedQuality),
                CompressionStep(clampedEdge, minOf(clampedQuality, STEP_MEDIUM_QUALITY)),
                CompressionStep(
                    minOf(clampedEdge, STEP_MEDIUM_LONG_EDGE_PX),
                    minOf(clampedQuality, STEP_LOW_QUALITY)
                ),
                CompressionStep(
                    minOf(clampedEdge, STEP_FALLBACK_LONG_EDGE_PX),
                    minOf(clampedQuality, STEP_LOW_QUALITY)
                )
            ).distinct()
        }

        fun estimateBase64Bytes(rawByteCount: Int): Int = if (rawByteCount <= 0) {
            0
        } else {
            ((rawByteCount + BASE64_PADDING_ROUND_UP) / BASE64_INPUT_BLOCK_BYTES) *
                BASE64_OUTPUT_BLOCK_BYTES
        }

        fun computeEffectiveImageBudget(maxTotalPayloadBytes: Int): Int {
            val reserve = if (maxTotalPayloadBytes > LARGE_BUDGET_THRESHOLD_BYTES) {
                JSON_ENVELOPE_RESERVE_BYTES
            } else {
                0
            }
            return if (maxTotalPayloadBytes <= 0) {
                0
            } else {
                (maxTotalPayloadBytes - reserve).coerceAtLeast(0)
            }
        }

        fun fitPayloadsWithinBudget(
            payloads: List<CompressedImagePayload>,
            maxTotalPayloadBytes: Int
        ): List<CompressedImagePayload> {
            if (maxTotalPayloadBytes <= 0) return emptyList()
            val accepted = mutableListOf<CompressedImagePayload>()
            var runningBytes = 0
            for (payload in payloads) {
                if (payload.sizeBytes <= 0) continue
                if (runningBytes + payload.sizeBytes <= maxTotalPayloadBytes) {
                    accepted += payload
                    runningBytes += payload.sizeBytes
                }
            }
            return accepted
        }
    }
}
