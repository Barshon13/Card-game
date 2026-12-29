package com.barshon.dak.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Pure (JVM-testable) limits for untrusted avatar payloads. A remote
 * avatar is a 72x72 JPEG thumb (< 7.5 KB, ~10k Base64 chars); anything
 * far beyond that is hostile/corrupt and must be rejected BEFORE decode
 * so a crafted payload cannot OOM the table (decompression bomb).
 */
object AvatarLimits {
    const val MAX_BASE64_CHARS = 16_384
    const val MAX_DECODED_BYTES = 12_288
    const val MAX_DIMENSION_PX = 512
    const val DISPLAY_MAX_EDGE_PX = 128
    const val LOCAL_MAX_EDGE_PX = 256
    const val CACHE_MAX_BYTES = 512 * 1024

    fun isBase64LengthAllowed(length: Int): Boolean = length in 1..MAX_BASE64_CHARS

    fun isDecodedByteCountAllowed(byteCount: Int): Boolean =
        byteCount in 1..MAX_DECODED_BYTES

    fun areDimensionsAllowed(width: Int, height: Int): Boolean =
        width in 1..MAX_DIMENSION_PX && height in 1..MAX_DIMENSION_PX

    /**
     * Smallest power-of-two BitmapFactory sample size that brings the
     * longest edge to at most [maxEdgePx] (ceil division, so the decoded
     * bitmap never exceeds the cap). Invalid input samples by 1.
     */
    fun sampleSizeForMaxEdge(width: Int, height: Int, maxEdgePx: Int): Int {
        val longest = maxOf(width, height)
        if (longest <= 0 || maxEdgePx <= 0) return 1
        var sample = 1
        while ((longest + sample - 1) / sample > maxEdgePx) {
            sample *= 2
        }
        return sample
    }
}

/**
 * Handles picking, center-cropping, resizing, persisting (`filesDir/custom_avatar.jpg`),
 * and Base64-thumbnail encoding (`72x72 < 8 KB`) for custom player profile pictures.
 */
object AvatarStorage {

    private const val CUSTOM_AVATAR_FILE = "custom_avatar.jpg"
    private const val LOCAL_SIZE_PX = 256
    private const val SYNC_THUMB_PX = 72
    private const val MAX_SYNC_BYTES = 7_500

    /** Byte-sized cache (512 KB): entry count alone let 24 large bitmaps pin tens of MB. */
    private val decodedCache = object : LruCache<String, Bitmap>(AvatarLimits.CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1)
    }

    fun customAvatarFile(context: Context): File = File(context.filesDir, CUSTOM_AVATAR_FILE)

    fun hasCustomAvatar(context: Context): Boolean = customAvatarFile(context).exists()

    fun loadLocalCustomAvatarBitmap(context: Context): Bitmap? {
        val file = customAvatarFile(context)
        if (!file.exists() || file.length() <= 0L) return null
        // Bounds first + sample to <=256px: a replaced/corrupt local file
        // must not decode at full (possibly huge) resolution on the UI path.
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = AvatarLimits.sampleSizeForMaxEdge(
                    bounds.outWidth,
                    bounds.outHeight,
                    AvatarLimits.LOCAL_MAX_EDGE_PX,
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun loadLocalAvatarBase64(context: Context): String? {
        val bmp = loadLocalCustomAvatarBitmap(context) ?: return null
        return encodeAvatarBase64(bmp)
    }

    /**
     * Cache-only lookup (no decode): lets Compose show a known avatar
     * instantly and decode misses off the main thread instead.
     */
    fun peekCachedAvatarBase64(base64: String?): Bitmap? {
        val clean = base64?.trim()?.takeIf { AvatarLimits.isBase64LengthAllowed(it.length) }
            ?: return null
        val cached = decodedCache.get(clean) ?: return null
        if (cached.isRecycled) {
            decodedCache.remove(clean)
            return null
        }
        return cached
    }

    fun decodeAvatarBase64(base64: String?): Bitmap? {
        val clean = base64?.trim()?.takeIf { AvatarLimits.isBase64LengthAllowed(it.length) }
            ?: return null
        peekCachedAvatarBase64(clean)?.let { return it }
        return runCatching {
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (!AvatarLimits.isDecodedByteCountAllowed(bytes.size)) return@runCatching null
            // Bounds before pixels: reject >512x512 outright, then sample
            // the accepted image down to <=128px for display.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (!AvatarLimits.areDimensionsAllowed(bounds.outWidth, bounds.outHeight)) {
                return@runCatching null
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = AvatarLimits.sampleSizeForMaxEdge(
                    bounds.outWidth,
                    bounds.outHeight,
                    AvatarLimits.DISPLAY_MAX_EDGE_PX,
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: return@runCatching null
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
     * Persists the 256x256 bitmap as `filesDir/custom_avatar.jpg` and
     * returns its `< 8 KB` Base64 thumbnail, or null when the save
     * did not actually land on disk. Callers must treat null as
     * "keep the previous avatar": returning a thumbnail for a failed
     * write showed the new photo for the session, then silently
     * reverted to the old/missing file on the next launch.
     */
    fun saveCustomAvatarBitmap(context: Context, bitmap256: Bitmap): String? {
        if (bitmap256.isRecycled) return null
        val square = if (bitmap256.width == LOCAL_SIZE_PX && bitmap256.height == LOCAL_SIZE_PX) {
            bitmap256
        } else {
            val sq = centerCropSquare(bitmap256)
            Bitmap.createScaledBitmap(sq, LOCAL_SIZE_PX, LOCAL_SIZE_PX, true)
        }
        // Encode first: a thumbnail that cannot be produced must not
        // leave a saved file the UI never adopts.
        val encoded = runCatching { encodeAvatarBase64(square) }.getOrNull()
        if (encoded.isNullOrBlank()) {
            Log.w("AvatarStorage", "avatar encode failed; not saving")
            return null
        }
        val destFile = customAvatarFile(context)
        val tmpFile = File(context.filesDir, "${CUSTOM_AVATAR_FILE}.tmp")
        val saved = runCatching {
            FileOutputStream(tmpFile).use { out ->
                check(square.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                    "avatar JPEG compress failed"
                }
                out.flush()
            }
            check(tmpFile.length() > 0L) { "avatar temp file is empty" }
            // Do not delete the old avatar first: if the rename fails the
            // previous photo must survive. renameTo can fail across some
            // OEM filesystems; fall back to a copy, and verify the
            // destination either way instead of assuming success.
            if (!tmpFile.renameTo(destFile)) {
                Log.w("AvatarStorage", "avatar rename failed, falling back to copy")
                tmpFile.inputStream().use { input ->
                    FileOutputStream(destFile).use { out -> input.copyTo(out) }
                }
                tmpFile.delete()
            }
            check(destFile.exists() && destFile.length() > 0L) {
                "avatar destination missing/empty after save"
            }
        }.onFailure {
            Log.w("AvatarStorage", "avatar save failed: ${it.message}")
            runCatching { tmpFile.delete() }
        }.isSuccess
        return if (saved) encoded else null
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
