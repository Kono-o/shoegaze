package app.shoegaze.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR codes: made for sharing looks, read from the viewfinder. */
object Codes {
    fun make(text: String): BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 2))

    /** [y] is a camera frame's brightness plane. */
    fun read(y: ByteArray, stride: Int, w: Int, h: Int): String? = read(PlanarYUVLuminanceSource(y, stride, h, 0, 0, w, h, false))
    fun read(s: LuminanceSource): String? = try { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(s)), mapOf(DecodeHintType.TRY_HARDER to true)).text } catch (_: Exception) { null }

    /** Only ordinary web links are offered for opening. */
    fun link(text: String): String? = text.trim().takeIf { it.length < 2000 && Regex("https?://[^\\s/]+\\.[^\\s]+", RegexOption.IGNORE_CASE).matches(it) }
}
