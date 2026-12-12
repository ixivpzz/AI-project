package io.github.ixivpzz.aidiary.core.media

import android.Manifest
import android.os.Build
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMetadataUtilsTest {
    @Test
    fun `detectAssetKind identifies English and Chinese screenshots from name or path`() {
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("Screenshot_20261206-143000.png", null)
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("screen_shot_order.jpg", "DCIM/Camera/")
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("Screen-Shot-Receipt.png", null)
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("ScreenCapture_1.png", null)
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("截屏_20261206_0915.png", null)
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("手机截图_01.jpg", null)
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("IMG_0012.png", "Pictures/Screenshots/")
        )
        assertEquals(
            AssetKind.SCREENSHOT,
            ExifReader.detectAssetKind("IMG_0013.png", "Pictures/屏幕截图/")
        )
    }

    @Test
    fun `detectAssetKind treats regular camera images and blanks as photos`() {
        assertEquals(
            AssetKind.PHOTO,
            ExifReader.detectAssetKind("IMG_20261206_180000.jpg", "DCIM/Camera/")
        )
        assertEquals(
            AssetKind.PHOTO,
            ExifReader.detectAssetKind("PXL_20261206_093011222.jpg", "DCIM/Camera/")
        )
        assertEquals(
            AssetKind.PHOTO,
            ExifReader.detectAssetKind("DSC04210.JPG", null)
        )
        assertEquals(
            AssetKind.PHOTO,
            ExifReader.detectAssetKind(null, null)
        )
    }

    @Test
    fun `sha256Hex produces deterministic 64-char hex digest matching streaming hash`() {
        assertEquals(EMPTY_SHA256, ExifReader.sha256Hex(ByteArray(0)))

        val payload = "ai-diary-sample-image-bytes".encodeToByteArray()
        val digestA = ExifReader.sha256Hex(payload)
        val digestB = ExifReader.sha256Hex(payload)
        val differentDigest = ExifReader.sha256Hex("ai-diary-sample-image-bytes!".encodeToByteArray())

        assertEquals(SHA256_HEX_LENGTH, digestA.length)
        assertEquals(digestA, digestB)
        assertNotEquals(digestA, differentDigest)

        val largePayload = ByteArray(LARGE_STREAM_SIZE) { index -> (index % BYTE_MODULO).toByte() }
        val expectedLargeHash = ExifReader.sha256Hex(largePayload)
        val streamedLargeHash = ExifReader.computeSha256(ByteArrayInputStream(largePayload))
        assertEquals(expectedLargeHash, streamedLargeHash)
    }

    @Test
    fun `computeOcrSampleSize keeps decoded long edge within max limit`() {
        assertEquals(1, OcrProcessor.computeOcrSampleSize(WIDTH_SMALL, HEIGHT_SMALL))
        assertEquals(1, OcrProcessor.computeOcrSampleSize(EDGE_EXACT, HEIGHT_MEDIUM))
        assertEquals(2, OcrProcessor.computeOcrSampleSize(WIDTH_FHD, HEIGHT_FHD))
        assertEquals(2, OcrProcessor.computeOcrSampleSize(WIDTH_QHD, HEIGHT_QHD))
        assertEquals(4, OcrProcessor.computeOcrSampleSize(WIDTH_4K_CAMERA, HEIGHT_4K_CAMERA))
        assertEquals(SAMPLE_EIGHT, OcrProcessor.computeOcrSampleSize(WIDTH_ULTRA, HEIGHT_4K_CAMERA))
        assertEquals(2, OcrProcessor.computeOcrSampleSize(HEIGHT_FHD, WIDTH_PORTRAIT))
        assertEquals(1, OcrProcessor.computeOcrSampleSize(0, HEIGHT_SMALL))
        assertEquals(1, OcrProcessor.computeOcrSampleSize(-1, -1))
    }

    @Test
    fun `shouldUseSystemPhotoPicker falls back on Android 11 and below`() {
        assertFalse(
            PhotoPickerContract.shouldUseSystemPhotoPicker(
                sdkInt = Build.VERSION_CODES.R,
                systemPickerReportedAvailable = true
            )
        )
        assertFalse(
            PhotoPickerContract.shouldUseSystemPhotoPicker(
                sdkInt = Build.VERSION_CODES.Q,
                systemPickerReportedAvailable = true
            )
        )
        assertFalse(
            PhotoPickerContract.shouldUseSystemPhotoPicker(
                sdkInt = Build.VERSION_CODES.S,
                systemPickerReportedAvailable = false
            )
        )
        assertTrue(
            PhotoPickerContract.shouldUseSystemPhotoPicker(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                systemPickerReportedAvailable = true
            )
        )
    }

    @Test
    fun `resolveAccessLevel handles Android 14 partial access and Android 13 states`() {
        assertEquals(
            MediaAccessLevel.FULL,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasReadMediaImages = true,
                hasVisualUserSelected = true,
                hasReadExternalStorage = false
            )
        )
        assertEquals(
            MediaAccessLevel.PARTIAL,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasReadMediaImages = false,
                hasVisualUserSelected = true,
                hasReadExternalStorage = false
            )
        )
        assertEquals(
            MediaAccessLevel.DENIED,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasReadMediaImages = false,
                hasVisualUserSelected = false,
                hasReadExternalStorage = true
            )
        )
        assertEquals(
            MediaAccessLevel.FULL,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                hasReadMediaImages = true,
                hasVisualUserSelected = false,
                hasReadExternalStorage = false
            )
        )
        assertEquals(
            MediaAccessLevel.DENIED,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                hasReadMediaImages = false,
                hasVisualUserSelected = true,
                hasReadExternalStorage = false
            )
        )
        assertEquals(
            MediaAccessLevel.FULL,
            MediaPermissionHelper.resolveAccessLevel(
                sdkInt = Build.VERSION_CODES.S,
                hasReadMediaImages = false,
                hasVisualUserSelected = false,
                hasReadExternalStorage = true
            )
        )
    }

    @Test
    fun `requiredPermissionsForScan and fallback messages match Android OS version`() {
        assertArrayEquals(
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ),
            MediaPermissionHelper.requiredPermissionsForScan(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        )
        assertArrayEquals(
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES),
            MediaPermissionHelper.requiredPermissionsForScan(Build.VERSION_CODES.TIRAMISU)
        )
        assertArrayEquals(
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
            MediaPermissionHelper.requiredPermissionsForScan(Build.VERSION_CODES.R)
        )

        assertTrue(MediaPermissionHelper.canQueryTodayMediaStore(MediaAccessLevel.FULL))
        assertTrue(MediaPermissionHelper.canQueryTodayMediaStore(MediaAccessLevel.PARTIAL))
        assertFalse(MediaPermissionHelper.canQueryTodayMediaStore(MediaAccessLevel.DENIED))
        assertTrue(MediaPermissionHelper.deniedFallbackMessageZh().contains("选图器"))
        assertTrue(MediaPermissionHelper.partialAccessNoticeZh().contains("部分照片"))
    }

    @Test
    fun `computeDayBounds calculates timezone-aware 24 hour window`() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val bounds = MediaPermissionHelper.computeDayBounds("2026-12-06", shanghai)

        assertEquals(Instant.parse("2026-12-05T16:00:00Z").toEpochMilli(), bounds?.startMillis)
        assertEquals(Instant.parse("2026-12-06T16:00:00Z").toEpochMilli(), bounds?.endMillisExclusive)
        assertEquals(Instant.parse("2026-12-05T16:00:00Z").epochSecond, bounds?.startSeconds)
        assertEquals(Instant.parse("2026-12-06T16:00:00Z").epochSecond, bounds?.endSecondsExclusive)

        val utcBounds = MediaPermissionHelper.computeDayBounds("2026-12-06", ZoneOffset.UTC)
        assertEquals(Instant.parse("2026-12-06T00:00:00Z").toEpochMilli(), utcBounds?.startMillis)

        assertNull(MediaPermissionHelper.computeDayBounds(""))
        assertNull(MediaPermissionHelper.computeDayBounds("invalid-date"))
    }

    private companion object {
        const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        const val SHA256_HEX_LENGTH = 64
        const val LARGE_STREAM_SIZE = 20000
        const val BYTE_MODULO = 251
        const val WIDTH_SMALL = 800
        const val HEIGHT_SMALL = 600
        const val EDGE_EXACT = 1280
        const val HEIGHT_MEDIUM = 960
        const val WIDTH_FHD = 1920
        const val HEIGHT_FHD = 1080
        const val WIDTH_QHD = 2560
        const val HEIGHT_QHD = 1440
        const val WIDTH_4K_CAMERA = 4000
        const val HEIGHT_4K_CAMERA = 3000
        const val WIDTH_ULTRA = 6000
        const val WIDTH_PORTRAIT = 2400
        const val SAMPLE_EIGHT = 8
    }
}
