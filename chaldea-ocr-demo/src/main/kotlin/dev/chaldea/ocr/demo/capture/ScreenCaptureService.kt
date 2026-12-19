package dev.chaldea.ocr.demo.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import dev.chaldea.ocr.demo.TranslatedBlock
import android.view.WindowManager
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * User-consented screen capture foundation.
 *
 * The service emits only changed crops from the lower dialogue ROI. The listener owns
 * each delivered Bitmap and must recycle it after processing. No screenshot is written
 * to disk or sent over the network by this service.
 */
class ScreenCaptureService : Service() {
    interface FrameListener {
        fun onFrame(bitmap: Bitmap, capturedAtMillis: Long, screenWidth: Int, screenHeight: Int, roiLeft: Int, roiTop: Int)
        fun onCaptureStopped(reason: String)
    }

    inner class LocalBinder : Binder() {
        fun setListener(value: FrameListener?) {
            listener = value
            if (value != null) worker?.post { gate.reset() }
        }
        fun stop() {
            val handler = worker
            if (handler != null) handler.post { stopCapture("Detenida por el usuario.") }
            else stopCapture("Detenida por el usuario.")
        }
        fun showTranslation(blocks: List<TranslatedBlock>) {
            mainHandler.post {
                if (!Settings.canDrawOverlays(this@ScreenCaptureService)) return@post
                val panel = overlay ?: FloatingTranslationOverlay(
                    this@ScreenCaptureService,
                    getSystemService(WINDOW_SERVICE) as WindowManager,
                ).also { overlay = it }
                runCatching { panel.show(blocks) }
            }
        }
        fun hideTranslation() { mainHandler.post { overlay?.hide() } }
        fun closeOverlay() { mainHandler.post { overlay?.close(); overlay = null } }
        fun isOverlayPaused(): Boolean = overlay?.isPaused() == true
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(true)
    @Volatile private var listener: FrameListener? = null
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var gate = FrameChangeGate()
    @Volatile private var overlay: FloatingTranslationOverlay? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0
    private var lastFrameDeliveredAt = 0L

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (intent == null || !intent.hasExtra(EXTRA_RESULT_DATA)) {
            stopCapture("Falta el consentimiento de captura de Android.")
            return START_NOT_STICKY
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultData == null) {
            stopCapture("El consentimiento de captura no es válido.")
            return START_NOT_STICKY
        }
        try {
            startCapture(resultCode, resultData)
        } catch (error: Exception) {
            stopCapture("No se pudo iniciar la captura: ${error.message ?: error.javaClass.simpleName}")
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Captura de pantalla", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Chaldea OCR está capturando")
            .setContentText("Solo procesa cambios en la región de diálogo. Detén la captura desde la app.")
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        check(stopped.compareAndSet(true, false)) { "La captura ya está activa." }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        densityDpi = metrics.densityDpi
        require(screenWidth > 0 && screenHeight > 0 && densityDpi > 0) { "Dimensiones de pantalla inválidas." }

        workerThread = HandlerThread("ChaldeaScreenCapture").also { it.start() }
        worker = Handler(workerThread!!.looper)
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureHandler = requireNotNull(worker) { "No se pudo iniciar el hilo de captura." }
        val activeProjection: MediaProjection = projectionManager.getMediaProjection(resultCode, resultData)
            ?: throw IllegalStateException("Android no entregó una sesión de MediaProjection válida.")
        projection = activeProjection
        activeProjection.registerCallback(projectionCallback, captureHandler)
        reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ source -> consumeLatest(source) }, captureHandler)
        virtualDisplay = activeProjection.createVirtualDisplay(
            "ChaldeaOCR",
            screenWidth,
            screenHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface,
            null,
            worker,
        )
    }

    private fun consumeLatest(source: ImageReader) {
        if (stopped.get()) return
        var image: Image? = null
        var bitmap: Bitmap? = null
        try {
            image = source.acquireLatestImage() ?: return
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameDeliveredAt < MIN_FRAME_INTERVAL_MS) return
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val roiLeft = (screenWidth / 10)
            val roiTop = (screenHeight * ROI_TOP_RATIO).toInt().coerceIn(0, screenHeight - 1)
            val roiWidth = max(1, screenWidth - roiLeft * 2)
            val roiHeight = max(1, screenHeight - roiTop)
            val samples = sampleLuminance(buffer, plane.rowStride, plane.pixelStride, roiLeft, roiTop, roiWidth, roiHeight)
            if (!gate.shouldProcess(roiWidth, roiHeight, samples)) return
            val delivered = copyRoi(buffer, plane.rowStride, plane.pixelStride, roiLeft, roiTop, roiWidth, roiHeight)
            bitmap = delivered
            val target = listener
            if (target == null) {
                delivered.recycle()
                bitmap = null
            } else {
                target.onFrame(delivered, now, screenWidth, screenHeight, roiLeft, roiTop)
                lastFrameDeliveredAt = now
                bitmap = null
            }
        } catch (error: Exception) {
            stopCapture("Error al leer un fotograma: ${error.message ?: error.javaClass.simpleName}")
        } finally {
            bitmap?.recycle()
            image?.close()
        }
    }

    private fun sampleLuminance(
        buffer: ByteBuffer, rowStride: Int, pixelStride: Int,
        left: Int, top: Int, width: Int, height: Int,
    ): IntArray {
        val result = IntArray(SAMPLE_COLUMNS * SAMPLE_ROWS)
        val base = buffer.position()
        for (row in 0 until SAMPLE_ROWS) {
            val y = top + ((row + 0.5f) * height / SAMPLE_ROWS).toInt().coerceAtMost(height - 1)
            for (column in 0 until SAMPLE_COLUMNS) {
                val x = left + ((column + 0.5f) * width / SAMPLE_COLUMNS).toInt().coerceAtMost(width - 1)
                val index = base + y * rowStride + x * pixelStride
                val red = buffer.get(index).toInt() and 0xff
                val green = buffer.get(index + 1).toInt() and 0xff
                val blue = buffer.get(index + 2).toInt() and 0xff
                result[row * SAMPLE_COLUMNS + column] = (77 * red + 150 * green + 29 * blue) shr 8
            }
        }
        return result
    }

    private fun copyRoi(
        buffer: ByteBuffer, rowStride: Int, pixelStride: Int,
        left: Int, top: Int, width: Int, height: Int,
    ): Bitmap {
        val pixels = IntArray(width * height)
        val base = buffer.position()
        for (y in 0 until height) {
            var index = base + (top + y) * rowStride + left * pixelStride
            val target = y * width
            for (x in 0 until width) {
                val red = buffer.get(index).toInt() and 0xff
                val green = buffer.get(index + 1).toInt() and 0xff
                val blue = buffer.get(index + 2).toInt() and 0xff
                val alpha = buffer.get(index + 3).toInt() and 0xff
                pixels[target + x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
                index += pixelStride
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun stopCapture(reason: String) {
        if (stopped.get()) {
            stopCaptureOnCaptureThread(reason)
            return
        }
        val handler = worker
        if (handler != null && Looper.myLooper() != handler.looper) {
            handler.post { stopCaptureOnCaptureThread(reason) }
            return
        }
        stopCaptureOnCaptureThread(reason)
    }

    private fun stopCaptureOnCaptureThread(reason: String) {
        if (!stopped.compareAndSet(false, true)) {
            stopForegroundCompat()
            stopSelf()
            return
        }
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { reader?.close() } catch (_: Exception) {}
        reader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        gate.reset()
        lastFrameDeliveredAt = 0L
        mainHandler.post {
            runCatching { overlay?.close() }
            overlay = null
        }
        runCatching { listener?.onCaptureStopped(reason) }
        stopForegroundCompat()
        stopSelf()
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { stopCapture("Android detuvo la proyección.") }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (Build.VERSION.SDK_INT < 34 || width <= 0 || height <= 0) return
            worker?.post {
                if (stopped.get() || (width == screenWidth && height == screenHeight)) return@post
                try {
                    val replacement = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                    replacement.setOnImageAvailableListener({ source -> consumeLatest(source) }, worker)
                    virtualDisplay?.resize(width, height, densityDpi)
                    virtualDisplay?.setSurface(replacement.surface)
                    val previous = reader
                    reader = replacement
                    previous?.setOnImageAvailableListener(null, null)
                    previous?.close()
                    screenWidth = width
                    screenHeight = height
                    gate.reset()
                } catch (error: Exception) {
                    stopCapture("No se pudo adaptar el tamaño de captura: ${error.message ?: error.javaClass.simpleName}")
                }
            }
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        stopCapture("Servicio cerrado.")
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "dev.chaldea.ocr.demo.capture.RESULT_CODE"
        const val EXTRA_RESULT_DATA = "dev.chaldea.ocr.demo.capture.RESULT_DATA"
        private const val CHANNEL_ID = "chaldea_screen_capture"
        private const val NOTIFICATION_ID = 8201
        private const val ROI_TOP_RATIO = 0.58f
        private const val SAMPLE_COLUMNS = 32
        private const val SAMPLE_ROWS = 24
        private const val MIN_FRAME_INTERVAL_MS = 400L
    }
}
