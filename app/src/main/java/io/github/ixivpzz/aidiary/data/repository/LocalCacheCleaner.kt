package io.github.ixivpzz.aidiary.data.repository

import io.github.ixivpzz.aidiary.core.log.SafeLog
import java.io.File
import java.io.IOException

internal object LocalCacheCleaner {
    const val DIARY_CACHE_DIR = "diary_cache"
    const val IMAGE_UPLOAD_TMP_DIR = "image_upload_tmp"
    const val IMAGE_CACHE_DIR = "image_cache"
    const val OCR_TMP_DIR = "ocr_tmp"

    private const val TAG = "LocalCacheCleaner"
    private val tempExtensions = setOf("jpg", "jpeg", "png", "webp", "tmp")

    fun clearDiaryCache(cacheDir: File, diaryId: String) {
        if (diaryId.isNotBlank() && isSafeSingleSegment(diaryId)) {
            val diaryCacheRoot = File(cacheDir, DIARY_CACHE_DIR)
            val targetDiaryDir = File(diaryCacheRoot, diaryId)
            if (isChildPath(parent = diaryCacheRoot, child = targetDiaryDir)) {
                deleteRecursivelySafely(targetDiaryDir)
            }
        }
        deleteRecursivelySafely(File(cacheDir, IMAGE_UPLOAD_TMP_DIR))
    }

    fun clearAllCache(cacheDir: File) {
        if (!cacheDir.exists() || !cacheDir.isDirectory) {
            return
        }
        val cacheSubDirs = listOf(
            DIARY_CACHE_DIR,
            IMAGE_UPLOAD_TMP_DIR,
            IMAGE_CACHE_DIR,
            OCR_TMP_DIR
        )
        cacheSubDirs.forEach { dirName ->
            deleteRecursivelySafely(File(cacheDir, dirName))
        }
        cacheDir.listFiles()?.forEach { child ->
            if (child.isFile && child.extension.lowercase() in tempExtensions) {
                deleteRecursivelySafely(child)
            }
        }
    }

    private fun isSafeSingleSegment(segment: String): Boolean =
        !segment.contains('/') && !segment.contains('\\') && !segment.contains("..")

    private fun isChildPath(parent: File, child: File): Boolean = try {
        val parentPath = parent.canonicalPath
        val childPath = child.canonicalPath
        childPath.startsWith("$parentPath${File.separator}")
    } catch (error: IOException) {
        SafeLog.w(TAG, "Failed to resolve cache directory path", error)
        false
    } catch (error: SecurityException) {
        SafeLog.w(TAG, "Security restriction while checking cache path", error)
        false
    }

    private fun deleteRecursivelySafely(target: File) {
        if (!target.exists()) {
            return
        }
        try {
            val deleted = target.deleteRecursively()
            if (!deleted) {
                SafeLog.w(TAG, "Unable to delete all cached files")
            }
        } catch (error: SecurityException) {
            SafeLog.w(TAG, "Security restriction while deleting cached files", error)
        } catch (error: IOException) {
            SafeLog.w(TAG, "I/O error while deleting cached files", error)
        }
    }
}
