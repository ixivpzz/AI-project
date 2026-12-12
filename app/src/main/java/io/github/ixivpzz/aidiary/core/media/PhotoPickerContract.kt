package io.github.ixivpzz.aidiary.core.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import io.github.ixivpzz.aidiary.core.log.SafeLog

/**
 * Cross-version multi-image selection contract:
 * prefers AndroidX system Photo Picker (no storage permission needed) and falls back
 * to ACTION_OPEN_DOCUMENT on Android 11 and below or when Photo Picker is unavailable.
 */
class PhotoPickerContract(private val maxItems: Int = DEFAULT_MAX_ITEMS) : ActivityResultContract<Unit, List<Uri>>() {
    private val pickMultipleContract = ActivityResultContracts.PickMultipleVisualMedia(maxItems)
    private val openDocumentsContract = ActivityResultContracts.OpenMultipleDocuments()

    init {
        require(maxItems > 1) { "maxItems must be greater than 1" }
    }

    override fun createIntent(context: Context, input: Unit): Intent = if (isPhotoPickerAvailable(context)) {
        val request = PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
            .build()
        pickMultipleContract.createIntent(context, request)
    } else {
        openDocumentsContract
            .createIntent(context, arrayOf(IMAGE_MIME_TYPE))
            .addCategory(Intent.CATEGORY_OPENABLE)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> =
        pickMultipleContract.parseResult(resultCode, intent)

    companion object {
        private const val TAG = "PhotoPickerContract"
        const val DEFAULT_MAX_ITEMS = 20
        const val IMAGE_MIME_TYPE = "image/*"

        fun isPhotoPickerAvailable(context: Context): Boolean = shouldUseSystemPhotoPicker(
            sdkInt = Build.VERSION.SDK_INT,
            systemPickerReportedAvailable = checkPlatformPhotoPickerAvailable(context)
        )

        internal fun shouldUseSystemPhotoPicker(sdkInt: Int, systemPickerReportedAvailable: Boolean): Boolean =
            sdkInt > Build.VERSION_CODES.R && systemPickerReportedAvailable

        private fun checkPlatformPhotoPickerAvailable(context: Context): Boolean = try {
            ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }

        /**
         * Best-effort persists read access for selected content:// URIs without copying
         * original images into app-private storage.
         */
        fun persistReadPermissions(context: Context, uris: List<Uri>, maxItems: Int = DEFAULT_MAX_ITEMS): List<String> {
            val resolver = context.contentResolver
            val acceptedUris = LinkedHashSet<String>()
            for (uri in uris) {
                if (acceptedUris.size >= maxItems) break
                val uriText = uri.toString().trim()
                if (uriText.isNotEmpty()) {
                    if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                        takePersistableReadPermissionBestEffort(resolver, uri)
                    }
                    acceptedUris += uriText
                }
            }
            return acceptedUris.toList()
        }

        private fun takePersistableReadPermissionBestEffort(resolver: ContentResolver, uri: Uri) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (securityError: SecurityException) {
                SafeLog.d(
                    TAG,
                    "Persistable URI permission unavailable (${securityError::class.java.simpleName})"
                )
            } catch (_: UnsupportedOperationException) {
                SafeLog.d(TAG, "Provider does not support persistable URI permissions")
            } catch (_: IllegalArgumentException) {
                SafeLog.d(TAG, "Invalid URI flags for persistable permission")
            }
        }
    }
}
