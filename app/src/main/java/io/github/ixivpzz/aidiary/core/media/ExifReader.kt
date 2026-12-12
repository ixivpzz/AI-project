package io.github.ixivpzz.aidiary.core.media

import android.content.Context
import android.database.Cursor
import android.database.SQLException
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import io.github.ixivpzz.aidiary.core.log.SafeLog
import io.github.ixivpzz.aidiary.core.time.DateUtils
import io.github.ixivpzz.aidiary.domain.model.AssetKind
import io.github.ixivpzz.aidiary.domain.repository.PhotoMetadataReader
import io.github.ixivpzz.aidiary.domain.repository.RawPhotoMetadata
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads EXIF capture timestamps, GPS coordinates, asset kind hints, and streaming SHA-256
 * hashes directly from content:// URIs without copying original files.
 */
class ExifReader(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault
) : PhotoMetadataReader {
    override suspend fun readMetadata(uri: String): RawPhotoMetadata = withContext(ioDispatcher) {
        val zoneId = zoneIdProvider()
        val trimmedUri = uri.trim()
        if (trimmedUri.isEmpty()) {
            RawPhotoMetadata(
                uri = uri,
                kind = AssetKind.PHOTO,
                takenAt = null,
                localDate = DateUtils.epochMillisToLocalDate(clockMillis(), zoneId)
            )
        } else {
            val parsedUri = Uri.parse(trimmedUri)
            val contentMeta = readContentMetadata(parsedUri)
            val exifData = readExifData(parsedUri, zoneId)
            val hash = readSha256Safely(parsedUri)
            val takenAt = exifData.takenAtMillis ?: contentMeta.fallbackTakenAtMillis
            val localDate = DateUtils.epochMillisToLocalDate(takenAt ?: clockMillis(), zoneId)
            val kind = detectAssetKind(
                displayName = contentMeta.displayName ?: parsedUri.lastPathSegment,
                relativePath = contentMeta.relativePath
            )

            RawPhotoMetadata(
                uri = trimmedUri,
                kind = kind,
                takenAt = takenAt,
                localDate = localDate,
                lat = exifData.lat,
                lng = exifData.lng,
                hash = hash
            )
        }
    }

    override suspend fun readMetadataBatch(uris: List<String>): List<RawPhotoMetadata> = withContext(ioDispatcher) {
        uris.map { uri -> readMetadata(uri) }
    }

    private fun readExifData(uri: Uri, zoneId: ZoneId): ParsedExifData = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val takenAtMillis = extractExifTimestamp(exif, zoneId)
            val latLong = exif.latLong?.takeIf { coords ->
                coords.size >= 2 && coords[0].isFinite() && coords[1].isFinite()
            }
            ParsedExifData(
                takenAtMillis = takenAtMillis,
                lat = latLong?.get(0),
                lng = latLong?.get(1)
            )
        } ?: ParsedExifData()
    } catch (ioError: IOException) {
        SafeLog.w(TAG, "Failed to read EXIF stream", ioError)
        ParsedExifData()
    } catch (securityError: SecurityException) {
        SafeLog.w(TAG, "Permission denied while reading EXIF", securityError)
        ParsedExifData()
    } catch (argError: IllegalArgumentException) {
        SafeLog.w(TAG, "Invalid URI while reading EXIF", argError)
        ParsedExifData()
    } catch (unsupportedError: UnsupportedOperationException) {
        SafeLog.w(TAG, "Unsupported URI while reading EXIF", unsupportedError)
        ParsedExifData()
    }

    private fun extractExifTimestamp(exif: ExifInterface, zoneId: ZoneId): Long? {
        val original = DateUtils.parseExifDateTimeToEpochMillis(
            exifDateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
            offsetTime = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
            zoneId = zoneId
        )
        val digitized = original ?: DateUtils.parseExifDateTimeToEpochMillis(
            exifDateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
            offsetTime = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED),
            zoneId = zoneId
        )
        return digitized ?: DateUtils.parseExifDateTimeToEpochMillis(
            exifDateTime = exif.getAttribute(ExifInterface.TAG_DATETIME),
            offsetTime = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME),
            zoneId = zoneId
        )
    }

    private fun readContentMetadata(uri: Uri): ContentQueryMetadata = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                extractCursorMetadata(cursor)
            } else {
                ContentQueryMetadata()
            }
        } ?: ContentQueryMetadata()
    } catch (securityError: SecurityException) {
        SafeLog.w(TAG, "Permission denied querying photo metadata", securityError)
        ContentQueryMetadata()
    } catch (argError: IllegalArgumentException) {
        SafeLog.w(TAG, "Invalid query querying photo metadata", argError)
        ContentQueryMetadata()
    } catch (sqlError: SQLException) {
        SafeLog.w(TAG, "SQL error querying photo metadata", sqlError)
        ContentQueryMetadata()
    } catch (unsupportedError: UnsupportedOperationException) {
        SafeLog.w(TAG, "Unsupported provider query for photo metadata", unsupportedError)
        ContentQueryMetadata()
    }

    private fun extractCursorMetadata(cursor: Cursor): ContentQueryMetadata {
        val displayName = cursor.getStringOrNull(OpenableColumns.DISPLAY_NAME)
        val relativePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cursor.getStringOrNull(MediaStore.MediaColumns.RELATIVE_PATH)
        } else {
            null
        }
        val dateTaken = cursor.getPositiveLongOrNull(MediaStore.Images.ImageColumns.DATE_TAKEN)
        val docLastModified = cursor.getPositiveLongOrNull(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val dateModifiedSeconds = cursor.getPositiveLongOrNull(MediaStore.MediaColumns.DATE_MODIFIED)
        val dateAddedSeconds = cursor.getPositiveLongOrNull(MediaStore.MediaColumns.DATE_ADDED)
        val fallbackMillis = dateTaken
            ?: docLastModified
            ?: dateModifiedSeconds?.let { it * MILLIS_PER_SECOND }
            ?: dateAddedSeconds?.let { it * MILLIS_PER_SECOND }
        return ContentQueryMetadata(
            displayName = displayName,
            relativePath = relativePath,
            fallbackTakenAtMillis = fallbackMillis
        )
    }

    private fun readSha256Safely(uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            computeSha256(stream)
        }
    } catch (ioError: IOException) {
        SafeLog.w(TAG, "Failed to compute SHA-256", ioError)
        null
    } catch (securityError: SecurityException) {
        SafeLog.w(TAG, "Permission denied while hashing photo", securityError)
        null
    } catch (argError: IllegalArgumentException) {
        SafeLog.w(TAG, "Invalid URI while hashing photo", argError)
        null
    } catch (unsupportedError: UnsupportedOperationException) {
        SafeLog.w(TAG, "Unsupported URI while hashing photo", unsupportedError)
        null
    }

    private fun Cursor.getStringOrNull(columnName: String): String? {
        val index = getColumnIndex(columnName)
        return if (index >= 0 && !isNull(index)) getString(index) else null
    }

    private fun Cursor.getPositiveLongOrNull(columnName: String): Long? {
        val index = getColumnIndex(columnName)
        return if (index >= 0 && !isNull(index)) {
            getLong(index).takeIf { it > 0L }
        } else {
            null
        }
    }

    private data class ParsedExifData(val takenAtMillis: Long? = null, val lat: Double? = null, val lng: Double? = null)

    private data class ContentQueryMetadata(
        val displayName: String? = null,
        val relativePath: String? = null,
        val fallbackTakenAtMillis: Long? = null
    )

    companion object {
        private const val TAG = "ExifReader"
        private const val SHA_256_ALGORITHM = "SHA-256"
        private const val STREAM_BUFFER_BYTES = 8192
        private const val MILLIS_PER_SECOND = 1000L
        private const val HEX_DIGITS = "0123456789abcdef"
        private const val HIGH_NIBBLE_SHIFT = 4
        private const val LOW_NIBBLE_MASK = 0x0f

        private val SCREENSHOT_KEYWORDS = listOf(
            "screenshot",
            "screen_shot",
            "screen-shot",
            "screencapture",
            "screen_capture",
            "截屏",
            "截图"
        )

        fun detectAssetKind(displayName: String?, relativePath: String?): AssetKind {
            val combined = buildString {
                if (!displayName.isNullOrBlank()) append(displayName)
                if (!relativePath.isNullOrBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(relativePath)
                }
            }.lowercase(Locale.ROOT)
            val isScreenshot = combined.isNotEmpty() &&
                SCREENSHOT_KEYWORDS.any { keyword -> combined.contains(keyword) }
            return if (isScreenshot) AssetKind.SCREENSHOT else AssetKind.PHOTO
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance(SHA_256_ALGORITHM).digest(bytes)
            return bytesToHex(digest)
        }

        fun computeSha256(inputStream: InputStream): String {
            val digest = MessageDigest.getInstance(SHA_256_ALGORITHM)
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var bytesRead = inputStream.read(buffer)
            while (bytesRead != -1) {
                if (bytesRead > 0) {
                    digest.update(buffer, 0, bytesRead)
                }
                bytesRead = inputStream.read(buffer)
            }
            return bytesToHex(digest.digest())
        }

        private fun bytesToHex(bytes: ByteArray): String {
            val builder = StringBuilder(bytes.size * 2)
            for (byte in bytes) {
                val value = byte.toInt()
                builder.append(HEX_DIGITS[(value ushr HIGH_NIBBLE_SHIFT) and LOW_NIBBLE_MASK])
                builder.append(HEX_DIGITS[value and LOW_NIBBLE_MASK])
            }
            return builder.toString()
        }
    }
}
