package dev.astrobaris.cosmosky.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class PreparedImageBlob(
    val bytes: ByteArray,
    val mimeType: String,
    val aspectRatio: AspectRatio,
)

object ImageCompressor {
    private const val MAX_DIMENSION_PX = 2000
    private const val MAX_BLOB_BYTES = 950_000

    suspend fun prepareForUpload(context: Context, uri: Uri): PreparedImageBlob = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: throw IllegalArgumentException("Unable to read selected image.")

        val srcWidth = boundsOpts.outWidth
        val srcHeight = boundsOpts.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) {
            throw IllegalArgumentException("Selected file is not a supported image.")
        }

        var inSampleSize = 1
        while (srcWidth / inSampleSize > MAX_DIMENSION_PX * 2 || srcHeight / inSampleSize > MAX_DIMENSION_PX * 2) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IllegalArgumentException("Failed to decode selected image.")

        val scaled = scaleIfNeeded(decoded, MAX_DIMENSION_PX)
        if (scaled !== decoded) {
            decoded.recycle()
        }

        try {
            val out = ByteArrayOutputStream()
            var quality = 88
            var compressed: ByteArray
            do {
                out.reset()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                compressed = out.toByteArray()
                quality -= 10
            } while (compressed.size > MAX_BLOB_BYTES && quality >= 40)

            PreparedImageBlob(
                bytes = compressed,
                mimeType = "image/jpeg",
                aspectRatio = AspectRatio(width = scaled.width, height = scaled.height),
            )
        } finally {
            scaled.recycle()
        }
    }

    private fun scaleIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
