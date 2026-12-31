package com.hypershutter.camera.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.model.OutputFormat
import com.hypershutter.camera.model.SavedPhoto
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CaptureExifMetadata(
    val mode: ExposureMode,
    val totalExposureSec: Double,
    val subShutterSec: Double,
    val frameCount: Int,
    val iso: Int,
    val lens: CameraLensInfo?,
    val usedDarkFrame: Boolean
)

/**
 * Handles MediaStore saving of JPEG/PNG/DNG long exposures with authentic EXIF shutter metadata,
 * plus fast gallery querying and safe deletion.
 */
object ExposureStorage {

    private const val ALBUM_FOLDER = "HyperShutter"
    private val fileTimestampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun saveProcessedBitmap(
        context: Context,
        bitmap: Bitmap,
        format: OutputFormat,
        metadata: CaptureExifMetadata
    ): Uri? {
        val stamp = fileTimestampFormat.format(Date())
        val durTag = CameraFormatters.formatDurationShort(metadata.totalExposureSec.toInt())
            .replace(" ", "")
            .replace("∞", "BULB")
        val filename = "HS_${metadata.mode.shortLabel}_${durTag}_${stamp}.${format.extension}"

        // Write into a temporary cache file first so ExifInterface can write complete EXIF tags reliably
        // before streaming cleanly into MediaStore on all Android API levels (26..35)!
        val tempFile = File(context.cacheDir, filename)
        try {
            FileOutputStream(tempFile).use { fos ->
                when (format) {
                    OutputFormat.JPEG_PRO -> bitmap.compress(Bitmap.CompressFormat.JPEG, 98, fos)
                    OutputFormat.PNG_LOSSLESS -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
            }

            // Write rich EXIF tags (JPEG & PNG both supported by AndroidX ExifInterface)
            try {
                val exif = ExifInterface(tempFile.absolutePath)
                exif.setAttribute(
                    ExifInterface.TAG_EXPOSURE_TIME,
                    String.format(Locale.US, "%.4f", metadata.totalExposureSec.coerceAtLeast(0.0001))
                )
                if (metadata.iso > 0) {
                    exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, metadata.iso.toString())
                }
                metadata.lens?.let { lens ->
                    exif.setAttribute(
                        ExifInterface.TAG_F_NUMBER,
                        String.format(Locale.US, "%.2f", lens.apertureF)
                    )
                    exif.setAttribute(
                        ExifInterface.TAG_FOCAL_LENGTH,
                        "${(lens.focalLengthMm * 100).toInt()}/100"
                    )
                }
                exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "HyperShutter 1.0")
                val darkTag = if (metadata.usedDarkFrame) " | DarkFrame" else ""
                exif.setAttribute(
                    ExifInterface.TAG_IMAGE_DESCRIPTION,
                    "HyperShutter ${metadata.mode.shortLabel} | Total ${CameraFormatters.formatShutterSeconds(metadata.totalExposureSec)} " +
                        "(${metadata.frameCount}x ${CameraFormatters.formatShutterSeconds(metadata.subShutterSec)}) | ISO ${metadata.iso}$darkTag"
                )
                exif.saveAttributes()
            } catch (_: Exception) {
                // EXIF is best-effort for PNG on older devices
            }

            return copyFileToMediaStore(context, tempFile, filename, format.mimeType)
        } catch (_: Exception) {
            return null
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Saves a native 10/12/14-bit RAW DNG file via Camera2 DngCreator in RAW_MAX mode.
     */
    fun saveRawDng(
        context: Context,
        rawImage: Image,
        characteristics: CameraCharacteristics,
        captureResult: TotalCaptureResult,
        orientationExif: Int
    ): Uri? {
        val stamp = fileTimestampFormat.format(Date())
        val filename = "HS_RAWMAX_${stamp}.dng"
        val tempFile = File(context.cacheDir, filename)
        return try {
            DngCreator(characteristics, captureResult).use { creator ->
                creator.setOrientation(orientationExif)
                creator.setDescription("HyperShutter RAW MAX Single-Shot Hardware Push")
                FileOutputStream(tempFile).use { fos ->
                    creator.writeImage(fos, rawImage)
                }
            }
            copyFileToMediaStore(context, tempFile, filename, "image/x-adobe-dng")
        } catch (_: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Saves raw JPEG bytes directly from RAW_MAX companion stream.
     */
    fun saveJpegBytes(context: Context, bytes: ByteArray, exposureSec: Double): Uri? {
        val stamp = fileTimestampFormat.format(Date())
        val durTag = CameraFormatters.formatShutterSeconds(exposureSec).replace("/", "-")
        val filename = "HS_RAWMAX_${durTag}_${stamp}.jpg"
        val tempFile = File(context.cacheDir, filename)
        return try {
            tempFile.writeBytes(bytes)
            copyFileToMediaStore(context, tempFile, filename, "image/jpeg")
        } catch (_: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    private fun copyFileToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri? {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_FOLDER")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                ALBUM_FOLDER
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            sourceFile.copyTo(dest, overwrite = true)
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, dest.absolutePath)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(dest)
        }
    }

    /**
     * Queries all photos captured by HyperShutter from MediaStore ordered newest-first.
     */
    fun loadGalleryPhotos(context: Context): List<SavedPhoto> {
        val list = mutableListOf<SavedPhoto>()
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.MIME_TYPE
        )
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("HS_%")
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        try {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Photo"
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    list.add(
                        SavedPhoto(
                            id = id,
                            uri = uri,
                            displayName = name,
                            dateTakenMs = cursor.getLong(dateCol) * 1000L,
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            mimeType = cursor.getString(mimeCol) ?: "image/jpeg"
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun readExifSummary(context: Context, uri: Uri): Map<String, String> {
        val map = linkedMapOf<String, String>()
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.let { map["Capture"] = it }
                exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let {
                    map["Total Exposure"] = CameraFormatters.formatShutterSeconds(it)
                }
                exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { map["ISO"] = "ISO $it" }
                exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { map["Aperture"] = "f/$it" }
                exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                    val parts = raw.split("/")
                    val mm = if (parts.size == 2 && parts[1].toDoubleOrNull() != null && parts[1].toDouble() > 0) {
                        parts[0].toDouble() / parts[1].toDouble()
                    } else raw.toDoubleOrNull()
                    if (mm != null) map["Focal Length"] = String.format(Locale.US, "%.1f mm", mm)
                }
                exif.getAttribute(ExifInterface.TAG_MODEL)?.let { map["Device"] = it }
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun deletePhoto(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    fun rotationToExifOrientation(rotationDegrees: Int): Int = when ((rotationDegrees + 360) % 360) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }
}
