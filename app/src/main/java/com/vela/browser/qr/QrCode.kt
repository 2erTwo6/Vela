package com.vela.browser.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * QR encoding / decoding built on the ZXing core library only.
 *
 * Decoding methods are synchronous and can be expensive for large images or camera frames, so
 * callers must run them off the main thread.
 */
object QrCode {
    /** Upper bound for images decoded from the gallery / network; larger ones are downscaled. */
    private const val MAX_IMAGE_SIDE = 2400

    private fun decodeHints(tryHarder: Boolean): Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to tryHarder,
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.ALSO_INVERTED to true
    )

    /** Render [text] as a square QR bitmap. Returns null when the text cannot be encoded. */
    fun encode(text: String, sizePx: Int): Bitmap? {
        if (text.isBlank() || sizePx <= 0) return null
        return try {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 2
            )
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Decode one camera preview frame (NV21 / YV12). Only the leading luminance (Y) plane is
     * read, which is the first width*height bytes for both formats.
     */
    fun decodeFrame(data: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || data.size < width * height) return null
        return try {
            val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
            decodeSource(source, tryHarder = false)
        } catch (_: Throwable) {
            null
        }
    }

    /** Decode a QR code from a bitmap (picked images, downloaded images, screenshots). */
    fun decode(bitmap: Bitmap): String? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        return try {
            var source = bitmap
            val maxSide = maxOf(source.width, source.height)
            if (maxSide > MAX_IMAGE_SIDE) {
                val scale = MAX_IMAGE_SIDE.toFloat() / maxSide
                val sw = (source.width * scale).toInt().coerceAtLeast(1)
                val sh = (source.height * scale).toInt().coerceAtLeast(1)
                source = Bitmap.createScaledBitmap(source, sw, sh, true)
            }
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            if (source !== bitmap) source.recycle()
            decodePixels(pixels, w, h)
        } catch (_: Throwable) {
            null
        }
    }

    /** Decode a QR code from an ARGB pixel array. */
    fun decodePixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val source = try {
            RGBLuminanceSource(width, height, pixels)
        } catch (_: Throwable) {
            return null
        }
        return decodeSource(source, tryHarder = true)
    }

    private fun decodeSource(source: LuminanceSource, tryHarder: Boolean): String? {
        val hints = decodeHints(tryHarder)
        val reader = MultiFormatReader()
        return try {
            try {
                reader.decode(BinaryBitmap(HybridBinarizer(source)), hints)?.text
            } catch (_: NotFoundException) {
                // Flat or tightly cropped images sometimes binarize better with a global threshold.
                try {
                    MultiFormatReader().decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints)?.text
                } catch (_: Throwable) {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Decode an image chosen through the system file picker. */
    fun decodeImageUri(context: Context, uri: Uri): String? {
        val bitmap = readBitmap(context, uri) ?: return null
        return try {
            decode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** Decode encoded image bytes downloaded from the network or embedded in a data: URL. */
    fun decodeBytes(bytes: ByteArray): String? {
        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            decode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun readBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_SIDE) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        } catch (_: Throwable) {
            null
        }
    }
}
