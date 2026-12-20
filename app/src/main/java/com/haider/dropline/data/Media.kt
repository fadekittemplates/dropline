package com.haider.dropline.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

object Media {

    fun typeOf(ctx: Context, uri: Uri): MediaType =
        if (ctx.contentResolver.getType(uri)?.startsWith("video") == true) MediaType.VIDEO else MediaType.IMAGE

    /**
     * Copies the picked file into the app's own storage, so it is still there at posting time.
     * Images are re-saved as JPEG (Instagram only takes JPEG).
     */
    fun importToApp(ctx: Context, uri: Uri, type: MediaType): File {
        val id = UUID.randomUUID().toString()
        return if (type == MediaType.VIDEO) {
            val out = File(Store.mediaDir, "$id.mp4")
            ctx.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Couldn't open the video" }
                out.outputStream().use { input.copyTo(it) }
            }
            out
        } else {
            val bytes = ctx.contentResolver.openInputStream(uri).use { requireNotNull(it) { "Couldn't open the image" }.readBytes() }
            saveJpeg(bytes, maxSide = 2160)
        }
    }

    fun saveJpeg(bytes: ByteArray, maxSide: Int = 2160): File {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalArgumentException("That file isn't a readable image")
        val out = File(Store.mediaDir, "${UUID.randomUUID()}.jpg")
        out.outputStream().use { scale(bmp, maxSide).compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return out
    }

    /** A small JPEG for Gemini to look at: a frame ~1s into a video, or the image itself. */
    fun previewJpeg(ctx: Context, uri: Uri, type: MediaType): ByteArray? = try {
        val bmp: Bitmap? = if (type == MediaType.VIDEO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime
            } finally {
                r.release()
            }
        } else {
            ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        }
        bmp?.let { toJpeg(scale(it, 768)) }
    } catch (e: Exception) {
        null
    }

    fun shrinkJpeg(bytes: ByteArray, maxSide: Int = 768): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        return toJpeg(scale(bmp, maxSide))
    }

    private fun toJpeg(b: Bitmap): ByteArray {
        val bos = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        return bos.toByteArray()
    }

    private fun scale(b: Bitmap, maxSide: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= maxSide) return b
        val f = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt(), (b.height * f).toInt(), true)
    }
}
