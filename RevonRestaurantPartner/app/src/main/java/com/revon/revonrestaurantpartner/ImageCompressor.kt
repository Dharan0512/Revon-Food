package com.revon.revonrestaurantpartner

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

/** Same approach and 400 KB limit as the rider KYC upload. Call off the main thread. */
object ImageCompressor {
    private const val MAX_SOURCE_BYTES = 15L * 1024 * 1024
    private const val MAX_BYTES = 400_000
    private const val MAX_SIDE = 1280

    class ImageException(message: String) : Exception(message)

    fun toJpeg(resolver: ContentResolver, uri: Uri): ByteArray {
        val type = resolver.getType(uri)
        if (type != null && type !in setOf("image/jpeg", "image/png", "image/webp")) {
            throw ImageException("Choose a JPG, PNG or WebP image.")
        }
        val source = resolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (output.size() > MAX_SOURCE_BYTES) {
                    throw ImageException("Choose an image smaller than 15 MB.")
                }
            }
            output.toByteArray()
        } ?: throw ImageException("The image could not be opened.")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth < 200 || bounds.outHeight < 200) {
            throw ImageException("Choose an image of at least 200 × 200 pixels.")
        }
        val options = BitmapFactory.Options().apply { inSampleSize = 1 }
        while (maxOf(bounds.outWidth, bounds.outHeight) / (options.inSampleSize * 2) >= MAX_SIDE) {
            options.inSampleSize *= 2
        }
        var bitmap = BitmapFactory.decodeByteArray(source, 0, source.size, options)
            ?: throw ImageException("This file is not a readable image.")

        val rotation = ExifInterface(source.inputStream()).rotationDegrees
        val longest = maxOf(bitmap.width, bitmap.height)
        val ratio = minOf(1f, MAX_SIDE.toFloat() / longest)
        val matrix = Matrix().apply {
            postScale(ratio, ratio)
            postRotate(rotation.toFloat())
        }
        bitmap = flatten(
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        )

        while (true) {
            for (quality in intArrayOf(85, 75, 65, 55, 45)) {
                val output = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                if (output.size() <= MAX_BYTES) return output.toByteArray()
            }
            val width = (bitmap.width * 0.8).toInt()
            val height = (bitmap.height * 0.8).toInt()
            if (width < 200 || height < 200) {
                throw ImageException("This image could not be made small enough.")
            }
            bitmap = bitmap.scale(width, height)
        }
    }

    /** JPEG has no transparency; without this, transparent PNG areas turn black. */
    private fun flatten(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(result).apply {
            drawColor(android.graphics.Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        return result
    }
}
