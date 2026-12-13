package ca.cgagnier.wlednativeandroid.ui.homeScreen.share

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeAnalyzerTest {
    private val analyzer = QrCodeAnalyzer {}

    /** Draws [text] as a QR code into a camera-like brightness plane whose rows are padded to [rowStride]. */
    private fun luminanceFor(text: String, size: Int, rowStride: Int): ByteArray {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
        val bytes = ByteArray(rowStride * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                bytes[y * rowStride + x] = if (matrix[x, y]) 0 else 0xFF.toByte()
            }
        }
        return bytes
    }

    @Test
    fun decodesQrCodeWithPaddedRows() {
        val link = "https://sinagtechlabs.com/sinaginstall.html?a=192.168.1.50"
        val plane = luminanceFor(link, size = 480, rowStride = 512)
        assertEquals(link, analyzer.decode(plane, rowStride = 512, width = 480, height = 480))
    }

    @Test
    fun returnsNullWhenFrameHasNoCode() {
        val blank = ByteArray(640 * 480) { 0x80.toByte() }
        assertNull(analyzer.decode(blank, rowStride = 640, width = 640, height = 480))
    }
}
