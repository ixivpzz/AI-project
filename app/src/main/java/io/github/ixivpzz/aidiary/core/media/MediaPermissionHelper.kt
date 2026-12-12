package io.github.ixivpzz.aidiary.core.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.SQLException
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import io.github.ixivpzz.aidiary.core.log.SafeLog
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

enum class MediaAccessLevel {
    FULL,
    PARTIAL,
    DENIED
}

internal data class DayTimeBounds(
    val startMillis: Long,
    val endMillisExclusive: Long,
    val startSeconds: Long,
    val endSecondsExclusive: Long
)

/**
 * Checks media library permissions (including Android 14+ partial access), supplies
 * Chinese fallback copy when denied, and performs scoped today-only MediaStore queries.
 */
object MediaPermissionHelper {
    private const val TAG = "MediaPermissionHelper"
    private const val MAX_TODAY_QUERY_COUNT = 200

    fun checkMediaAccessLevel(context: Context): MediaAccessLevel = resolveAccessLevel(
        sdkInt = Build.VERSION.SDK_INT,
        hasReadMediaImages = hasPermission(context, Manifest.permission.READ_MEDIA_IMAGES),
        hasVisualUserSelected = hasPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED),
        hasReadExternalStorage = hasPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    )

    internal fun resolveAccessLevel(
        sdkInt: Int,
        hasReadMediaImages: Boolean,
        hasVisualUserSelected: Boolean,
        hasReadExternalStorage: Boolean
    ): MediaAccessLevel = when {
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> when {
            hasReadMediaImages -> MediaAccessLevel.FULL
            hasVisualUserSelected -> MediaAccessLevel.PARTIAL
            else -> MediaAccessLevel.DENIED
        }

        sdkInt >= Build.VERSION_CODES.TIRAMISU -> {
            if (hasReadMediaImages) MediaAccessLevel.FULL else MediaAccessLevel.DENIED
        }

        else -> {
            if (hasReadExternalStorage) MediaAccessLevel.FULL else MediaAccessLevel.DENIED
        }
    }

    fun requiredPermissionsForScan(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> = when {
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )

        sdkInt >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES
        )

        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
    }

    fun canQueryTodayMediaStore(accessLevel: MediaAccessLevel): Boolean = accessLevel != MediaAccessLevel.DENIED

    fun accessStatusMessageZh(accessLevel: MediaAccessLevel): String = when (accessLevel) {
        MediaAccessLevel.FULL -> "已授权访问相册，可直接扫描当天照片，也可随时用选图器补充挑选。"
        MediaAccessLevel.PARTIAL -> "当前仅授权访问部分照片，系统仅会读取你勾选的照片；也可直接通过选图器挑选。"
        MediaAccessLevel.DENIED -> "未授予相册权限，你仍可通过系统选图器安全挑选照片，不会影响日记生成。"
    }

    @Suppress("FunctionOnlyReturningConstant")
    fun deniedFallbackMessageZh(): String = "未获得相册读取权限，请使用系统选图器手动挑选今天的照片；应用仅会读取你主动选中的照片。"

    @Suppress("FunctionOnlyReturningConstant")
    fun partialAccessNoticeZh(): String = "你选择了仅允许访问部分照片，当前仅能读取已勾选的照片；如需其他照片，可继续选图或调整权限。"

    fun queryTodayPhotoUris(
        context: Context,
        localDate: String,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<String> {
        val accessLevel = checkMediaAccessLevel(context)
        val bounds = if (canQueryTodayMediaStore(accessLevel)) {
            computeDayBounds(localDate, zoneId)
        } else {
            null
        }
        return if (bounds != null) {
            executeMediaStoreDayQuery(context, bounds)
        } else {
            emptyList()
        }
    }

    internal fun computeDayBounds(localDate: String, zoneId: ZoneId = ZoneId.systemDefault()): DayTimeBounds? {
        val trimmed = localDate.trim()
        val parsedDate = if (trimmed.isEmpty()) {
            null
        } else {
            try {
                LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE)
            } catch (_: DateTimeParseException) {
                null
            }
        }
        return parsedDate?.let { date ->
            val startInstant = date.atStartOfDay(zoneId).toInstant()
            val endInstant = date.plusDays(1).atStartOfDay(zoneId).toInstant()
            DayTimeBounds(
                startMillis = startInstant.toEpochMilli(),
                endMillisExclusive = endInstant.toEpochMilli(),
                startSeconds = startInstant.epochSecond,
                endSecondsExclusive = endInstant.epochSecond
            )
        }
    }

    private fun executeMediaStoreDayQuery(context: Context, bounds: DayTimeBounds): List<String> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED
        )
        val selection = "((" +
            "${MediaStore.Images.Media.DATE_TAKEN} >= ? AND ${MediaStore.Images.Media.DATE_TAKEN} < ?" +
            ") OR (" +
            "(${MediaStore.Images.Media.DATE_TAKEN} IS NULL OR ${MediaStore.Images.Media.DATE_TAKEN} <= 0) " +
            "AND ${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.DATE_ADDED} < ?" +
            "))"
        val selectionArgs = arrayOf(
            bounds.startMillis.toString(),
            bounds.endMillisExclusive.toString(),
            bounds.startSeconds.toString(),
            bounds.endSecondsExclusive.toString()
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} ASC, ${MediaStore.Images.Media.DATE_ADDED} ASC"
        return queryUrisSafely(context, projection, selection, selectionArgs, sortOrder)
    }

    private fun queryUrisSafely(
        context: Context,
        projection: Array<String>,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String
    ): List<String> {
        val uris = mutableListOf<String>()
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                if (idColumn >= 0) {
                    while (cursor.moveToNext() && uris.size < MAX_TODAY_QUERY_COUNT) {
                        val id = cursor.getLong(idColumn)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        uris += contentUri.toString()
                    }
                }
            }
        } catch (securityError: SecurityException) {
            SafeLog.w(TAG, "MediaStore query denied", securityError)
        } catch (argError: IllegalArgumentException) {
            SafeLog.w(TAG, "Invalid MediaStore query parameters", argError)
        } catch (sqlError: SQLException) {
            SafeLog.w(TAG, "MediaStore query SQL error", sqlError)
        }
        return uris
    }

    private fun hasPermission(context: Context, permission: String): Boolean = try {
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
