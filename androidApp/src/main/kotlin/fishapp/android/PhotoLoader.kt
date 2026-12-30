package fishapp.android

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** The photo cannot be used. [message] is shown to the user. */
class PhotoException(override val message: String, cause: Throwable? = null) : Exception(message, cause)

class LoadedPhoto(val bytes: ByteArray, val mimeType: String, val preview: ImageBitmap?)

/** Formats the backend (OpenCV) reads. Others, mostly HEIC from the gallery, are converted to JPEG. */
private val BACKEND_FORMATS = setOf("image/jpeg", "image/png", "image/webp")
private const val PREVIEW_EDGE = 1600
private const val CONVERTED_EDGE = 4096

/** Reads a photo for upload and preview. Blocking: call it from a background thread. */
fun loadPhoto(resolver: ContentResolver, uri: Uri): LoadedPhoto {
    val original = try {
        resolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (e: IOException) {
        throw PhotoException("讀不到這張照片，請重新選一次。", e)
    } catch (e: SecurityException) { // access to a gallery photo has expired
        throw PhotoException("讀不到這張照片，請重新選一次。", e)
    } ?: throw PhotoException("讀不到這張照片，請重新選一次。")

    // The real format, not the one the gallery claims.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
    val format = bounds.outMimeType
    if (format in BACKEND_FORMATS) {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, PREVIEW_EDGE) }
        val preview = BitmapFactory.decodeByteArray(original, 0, original.size, options)?.upright(original)
        return LoadedPhoto(original, format, preview?.asImageBitmap())
    }

    val decoded = decodeOther(original) ?: throw PhotoException("不支援這張照片的格式，請改用 JPEG。")
    val jpeg = ByteArrayOutputStream().also { decoded.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    val scale = PREVIEW_EDGE.toFloat() / maxOf(decoded.width, decoded.height)
    val preview = if (scale < 1f) {
        Bitmap.createScaledBitmap(decoded, maxOf(1, (decoded.width * scale).toInt()), maxOf(1, (decoded.height * scale).toInt()), true)
    } else decoded
    return LoadedPhoto(jpeg, "image/jpeg", preview.asImageBitmap())
}

/** Decodes upright (ImageDecoder applies the rotation). Null if this phone cannot read the format. */
private fun decodeOther(bytes: ByteArray): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height, CONVERTED_EDGE))
        }
    } catch (e: IOException) {
        null
    }
}

/** Smallest power of two that brings the longest edge down to [maxEdge] or less. */
private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
    var sample = 1
    while (maxOf(width, height) / sample > maxEdge) sample *= 2
    return sample
}

/** BitmapFactory ignores the EXIF rotation, so portrait photos would be shown lying down. */
private fun Bitmap.upright(original: ByteArray): Bitmap {
    val orientation = try {
        ExifInterface(ByteArrayInputStream(original))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: IOException) {
        return this
    }
    val m = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
        else -> return this
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, m, true)
}
