package io.github.ixivpzz.aidiary.domain.repository

import io.github.ixivpzz.aidiary.domain.model.SourceAsset

interface ImageEncoder {
    suspend fun compressForUpload(
        assets: List<SourceAsset>,
        maxCount: Int = DEFAULT_MAX_COUNT,
        maxLongEdgePx: Int = DEFAULT_MAX_LONG_EDGE_PX,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY,
        maxTotalPayloadBytes: Int = DEFAULT_MAX_TOTAL_PAYLOAD_BYTES
    ): List<CompressedImagePayload>

    companion object {
        const val DEFAULT_MAX_COUNT = 6
        const val DEFAULT_MAX_LONG_EDGE_PX = 1024
        const val DEFAULT_JPEG_QUALITY = 80
        const val DEFAULT_MAX_TOTAL_PAYLOAD_BYTES = 4 * 1024 * 1024
    }
}
