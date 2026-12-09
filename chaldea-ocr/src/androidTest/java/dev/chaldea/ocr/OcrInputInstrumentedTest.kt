package dev.chaldea.ocr

import android.graphics.Bitmap
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrInputInstrumentedTest {
    @Test
    fun recycledBitmapIsRejected() {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val input = OcrInput(bitmap)
        bitmap.recycle()

        var rejected = false
        try {
            input.requireUsable()
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("A recycled input must be rejected.", rejected)
    }

    @Test
    fun changedBitmapDimensionsAreRejected() {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val input = OcrInput(bitmap)
        bitmap.reconfigure(2, 8, Bitmap.Config.ARGB_8888)

        var rejected = false
        try {
            input.requireUsable()
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("Changed dimensions must be rejected.", rejected)
        bitmap.recycle()
    }

    @Test
    fun softwareBitmapLeaseBorrowsWithoutRecyclingInput() {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val lease = OcrInput(bitmap).acquireCpuBitmap()

        assertSame(bitmap, lease.bitmap)
        lease.close()
        assertFalse(bitmap.isRecycled)
        bitmap.recycle()
    }

    @Test
    fun cancelledSignalBecomesTypedOcrFailure() {
        val signal = android.os.CancellationSignal()
        signal.cancel()

        var code: OcrErrorCode? = null
        try {
            throwIfOcrCancelled(signal)
        } catch (error: OcrException) {
            code = error.code
        }
        assertEquals(OcrErrorCode.CANCELLED, code)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun hardwareBitmapIsCopiedAndLeaseRecyclesOnlyTheCopy() {
        val software = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val hardware = software.copy(Bitmap.Config.HARDWARE, false)
            ?: throw AssertionError("This emulator could not create a hardware bitmap.")
        software.recycle()

        assertEquals(Bitmap.Config.HARDWARE, hardware.config)
        val lease = OcrInput(hardware).acquireCpuBitmap()

        assertNotSame(hardware, lease.bitmap)
        assertEquals(Bitmap.Config.ARGB_8888, lease.bitmap.config)
        lease.close()
        assertTrue(lease.bitmap.isRecycled)
        assertFalse(hardware.isRecycled)
        hardware.recycle()
    }
}
