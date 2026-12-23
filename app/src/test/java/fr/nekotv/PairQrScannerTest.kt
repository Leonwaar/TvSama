package fr.nekotv

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Test

class PairQrScannerTest {
    @Test fun cameraFrameDecodesTvPairingQr() {
        val payload = "tvsama://pair?host=192.168.1.20&token=abcdefghijklmnop"
        val size = 240
        val image = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)
        val nv21 = ByteArray(size * size * 3 / 2) { -1 }
        for (y in 0 until size) for (x in 0 until size)
            nv21[y * size + x] = if (image[x, y]) 0 else -1
        assertEquals(payload, PairQrScannerActivity.decodeQrFrame(nv21, size, size))
    }
}
