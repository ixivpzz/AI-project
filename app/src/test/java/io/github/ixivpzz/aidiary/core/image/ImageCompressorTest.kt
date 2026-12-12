package io.github.ixivpzz.aidiary.core.image

import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.model.SourceAsset
import io.github.ixivpzz.aidiary.domain.repository.CompressedImagePayload
import io.github.ixivpzz.aidiary.domain.repository.ImageEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCompressorTest {
    @Test
    fun `calculateInSampleSize computes power of two preserving target long edge`() {
        assertEquals(1, ImageCompressor.calculateInSampleSize(WIDTH_SMALL, HEIGHT_SMALL, DEFAULT_EDGE))
        assertEquals(1, ImageCompressor.calculateInSampleSize(DEFAULT_EDGE, HEIGHT_SMALL, DEFAULT_EDGE))
        assertEquals(2, ImageCompressor.calculateInSampleSize(WIDTH_2X, HEIGHT_2X, DEFAULT_EDGE))
        assertEquals(SAMPLE_SIZE_4, ImageCompressor.calculateInSampleSize(WIDTH_4X, HEIGHT_4X, DEFAULT_EDGE))
        assertEquals(SAMPLE_SIZE_4, ImageCompressor.calculateInSampleSize(HEIGHT_4X, WIDTH_4X, DEFAULT_EDGE))
        assertEquals(1, ImageCompressor.calculateInSampleSize(0, HEIGHT_SMALL, DEFAULT_EDGE))
        assertEquals(1, ImageCompressor.calculateInSampleSize(WIDTH_SMALL, -1, DEFAULT_EDGE))
    }

    @Test
    fun `selectPrioritizedAssets orders by importance desc then takenAt asc and caps at six`() {
        val assets = listOf(
            sampleAsset(id = "a1", importance = 1, takenAt = TIMESTAMP_T3),
            sampleAsset(id = "a2", importance = PRIORITY_HIGH, takenAt = TIMESTAMP_T2),
            sampleAsset(id = "a3", importance = PRIORITY_HIGH, takenAt = TIMESTAMP_T1),
            sampleAsset(id = "a4", importance = 0, takenAt = TIMESTAMP_T1),
            sampleAsset(id = "a5", importance = 2, takenAt = null),
            sampleAsset(id = "a6", importance = 2, takenAt = TIMESTAMP_T1),
            sampleAsset(id = "a7", importance = 2, takenAt = TIMESTAMP_T2),
            sampleAsset(id = "a8", importance = 0, takenAt = TIMESTAMP_T2)
        )

        val selected = ImageCompressor.selectPrioritizedAssets(assets, ImageEncoder.DEFAULT_MAX_COUNT)

        assertEquals(ImageEncoder.DEFAULT_MAX_COUNT, selected.size)
        assertEquals(
            listOf("a3", "a2", "a6", "a7", "a5", "a1"),
            selected.map { it.id }
        )
        assertEquals(emptyList<SourceAsset>(), ImageCompressor.selectPrioritizedAssets(assets, 0))
    }

    @Test
    fun `estimateBase64Bytes reflects roughly thirty three percent expansion`() {
        assertEquals(0, ImageCompressor.estimateBase64Bytes(0))
        assertEquals(4, ImageCompressor.estimateBase64Bytes(3))
        assertEquals(8, ImageCompressor.estimateBase64Bytes(4))
        assertEquals(EXPECTED_BASE64_FOR_300K, ImageCompressor.estimateBase64Bytes(RAW_300K))
    }

    @Test
    fun `fitPayloadsWithinBudget trims items exceeding total budget`() {
        val payloads = listOf(
            CompressedImagePayload(assetId = "1", base64Jpeg = "x", sizeBytes = PAYLOAD_1_5M),
            CompressedImagePayload(assetId = "2", base64Jpeg = "x", sizeBytes = PAYLOAD_1_5M),
            CompressedImagePayload(assetId = "3", base64Jpeg = "x", sizeBytes = PAYLOAD_1_5M),
            CompressedImagePayload(assetId = "4", base64Jpeg = "x", sizeBytes = PAYLOAD_500K)
        )

        val fitted = ImageCompressor.fitPayloadsWithinBudget(
            payloads = payloads,
            maxTotalPayloadBytes = ImageEncoder.DEFAULT_MAX_TOTAL_PAYLOAD_BYTES
        )

        assertEquals(listOf("1", "2", "4"), fitted.map { it.assetId })
        assertTrue(fitted.sumOf { it.sizeBytes } <= ImageEncoder.DEFAULT_MAX_TOTAL_PAYLOAD_BYTES)
    }

    @Test
    fun `buildCompressionSteps degrades quality and resolution progressively`() {
        val defaultSteps = ImageCompressor.buildCompressionSteps(
            initialMaxLongEdgePx = ImageEncoder.DEFAULT_MAX_LONG_EDGE_PX,
            initialJpegQuality = ImageEncoder.DEFAULT_JPEG_QUALITY
        )
        assertEquals(
            listOf(
                ImageCompressor.CompressionStep(DEFAULT_EDGE, QUALITY_80),
                ImageCompressor.CompressionStep(DEFAULT_EDGE, QUALITY_65),
                ImageCompressor.CompressionStep(EDGE_768, QUALITY_50),
                ImageCompressor.CompressionStep(EDGE_640, QUALITY_50)
            ),
            defaultSteps
        )

        val retrySteps = ImageCompressor.buildCompressionSteps(
            initialMaxLongEdgePx = EDGE_640,
            initialJpegQuality = QUALITY_60
        )
        assertEquals(
            listOf(
                ImageCompressor.CompressionStep(EDGE_640, QUALITY_60),
                ImageCompressor.CompressionStep(EDGE_640, QUALITY_50)
            ),
            retrySteps
        )
    }

    private fun sampleAsset(id: String, importance: Int, takenAt: Long?): SourceAsset = SourceAsset(
        id = id,
        diaryId = "d1",
        kind = AssetKind.PHOTO,
        uri = "content://media/external/images/media/$id",
        takenAt = takenAt,
        importance = importance
    )

    private companion object {
        const val DEFAULT_EDGE = 1024
        const val WIDTH_SMALL = 800
        const val HEIGHT_SMALL = 600
        const val WIDTH_2X = 2048
        const val HEIGHT_2X = 1536
        const val WIDTH_4X = 4096
        const val HEIGHT_4X = 3072
        const val SAMPLE_SIZE_4 = 4
        const val PRIORITY_HIGH = 5
        const val TIMESTAMP_T1 = 1_700_000_100_000L
        const val TIMESTAMP_T2 = 1_700_000_200_000L
        const val TIMESTAMP_T3 = 1_700_000_300_000L
        const val RAW_300K = 300_000
        const val EXPECTED_BASE64_FOR_300K = 400_000
        const val PAYLOAD_1_5M = 1_500_000
        const val PAYLOAD_500K = 500_000
        const val QUALITY_80 = 80
        const val QUALITY_65 = 65
        const val QUALITY_60 = 60
        const val QUALITY_50 = 50
        const val EDGE_768 = 768
        const val EDGE_640 = 640
    }
}
