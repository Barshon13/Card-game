package com.barshon.dak.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Handles picking, center-cropping, resizing, persisting (`filesDir/custom_avatar.jpg`),
 * and Base64-thumbnail encoding (`72x72 < 8 KB`) for custom player profile pictures.
 */
object AvatarStorage {

    private const val CUSTOM_AVATAR_FILE = "custom_avatar.jpg"
    private const val LOCAL_SIZE_PX = 256
    private const val SYNC_THUMB_PX = 72
    private const val MAX_SYNC_BYTES = 7_500

    private val decodedCache = object : LruCache<String, Bitmap>(24) {}

    fun customAvatarFile(context: Context): File = File(context.filesDir, CUSTOM_AVATAR_FILE)

    fun hasCustomAvatar(context: Context): Boolean = customAvatarFile(context).exists()

    fun loadLocalCustomAvatarBitmap(context: Context): Bitmap? {
        val file = customAvatarFile(context)
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    fun loadLocalAvatarBase64(context: Context): String? {
        val bmp = loadLocalCustomAvatarBitmap(context) ?: return null
        return encodeAvatarBase64(bmp)
    }

    fun decodeAvatarBase64(base64: String?): Bitmap? {
        val clean = base64?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        decodedCache.get(clean)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        return runCatching {
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            decodedCache.put(clean, bmp)
            bmp
        }.getOrNull()
    }

    /**
     * Decodes a gallery image Uri into a 256x256 center-cropped JPEG bitmap (without saving to disk yet).
     */
    fun processGalleryUriToPreview(context: Context, uri: Uri): Pair<Bitmap, String>? {
        val raw = decodeScaledBitmapFromUri(context, uri, maxEdgePx = 640) ?: return null
        val cropped = centerCropSquare(raw)
        val final256 = if (cropped.width == LOCAL_SIZE_PX && cropped.height == LOCAL_SIZE_PX) {
            cropped
        } else {
            Bitmap.createScaledBitmap(cropped, LOCAL_SIZE_PX, LOCAL_SIZE_PX, true)
        }
        if (cropped !== raw && !raw.isRecycled) raw.recycle()
        if (final256 !== cropped && !cropped.isRecycled) cropped.recycle()

        val base64Thumb = encodeAvatarBase64(final256)
        return final256 to base64Thumb
    }

    /**
     * Persists the 256x256 bitmap as `filesDir/custom_avatar.jpg` and returns its `< 8 KB` Base64 thumbnail.
     */
    fun saveCustomAvatarBitmap(context: Context, bitmap256: Bitmap): String {
        val square = if (bitmap256.width == LOCAL_SIZE_PX && bitmap256.height == LOCAL_SIZE_PX) {
            bitmap256
        } else {
            val sq = centerCropSquare(bitmap256)
            Bitmap.createScaledBitmap(sq, LOCAL_SIZE_PX, LOCAL_SIZE_PX, true)
        }
        val destFile = customAvatarFile(context)
        val tmpFile = File(context.filesDir, "${CUSTOM_AVATAR_FILE}.tmp")
        runCatching {
            FileOutputStream(tmpFile).use { out ->
                square.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
            }
            if (destFile.exists()) destFile.delete()
            tmpFile.renameTo(destFile)
        }
        return encodeAvatarBase64(square)
    }

    fun deleteCustomAvatar(context: Context) {
        runCatching {
            val file = customAvatarFile(context)
            if (file.exists()) file.delete()
        }
    }

    fun encodeAvatarBase64(bitmap: Bitmap): String {
        val square = centerCropSquare(bitmap)
        val thumb = if (square.width == SYNC_THUMB_PX && square.height == SYNC_THUMB_PX) {
            square
        } else {
            Bitmap.createScaledBitmap(square, SYNC_THUMB_PX, SYNC_THUMB_PX, true)
        }
        val stream = ByteArrayOutputStream()
        var chosenBytes = ByteArray(0)
        for (quality in intArrayOf(76, 64, 52, 40, 28, 18)) {
            stream.reset()
            thumb.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            chosenBytes = stream.toByteArray()
            if (chosenBytes.size <= MAX_SYNC_BYTES) break
        }
        if (thumb !== square && thumb !== bitmap && !thumb.isRecycled) thumb.recycle()
        if (square !== bitmap && !square.isRecycled) square.recycle()
        val encoded = Base64.encodeToString(chosenBytes, Base64.NO_WRAP)
        return encoded
    }

    private fun centerCropSquare(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w == h) return source
        val side = min(w, h).coerceAtLeast(1)
        val x = ((w - side) / 2).coerceAtLeast(0)
        val y = ((h - side) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(source, x, y, side, side)
    }

    private fun decodeScaledBitmapFromUri(context: Context, uri: Uri, maxEdgePx: Int): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    if (longest > maxEdgePx && longest > 0) {
                        val sample = (longest / maxEdgePx).coerceAtLeast(1)
                        decoder.setTargetSampleSize(sample)
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val longest = max(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (longest / sampleSize > maxEdgePx * 2) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        }.getOrNull()
    }
}
