package dev.chaldea.ocr.demo

import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Build
import android.media.projection.MediaProjectionManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.OcrWritingDirection
import dev.chaldea.ocr.paddle.PaddleModelFiles
import dev.chaldea.ocr.paddle.PaddleOcrEngine
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import dev.chaldea.ocr.demo.capture.ScreenCaptureService

class MainActivity : Activity() {
    private data class CaptureFrame(
        val bitmap: Bitmap,
        val screenWidth: Int,
        val screenHeight: Int,
        val roiLeft: Int,
        val roiTop: Int,
    )
    private data class TranslationRequest(val result: OcrResult, val fingerprint: String)
    private val worker = Executors.newSingleThreadExecutor()
    private val translationScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var pendingTranslationFuture: ScheduledFuture<*>? = null
    private val pendingTranslation = AtomicReference<TranslationRequest?>(null)
    @Volatile private var lastScheduledFingerprint = ""
    @Volatile private var lastTranslatedFingerprint = ""
    @Volatile private var autoTranslateEnabled = true
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var chooseButton: Button
    private lateinit var importModelButton: Button
    private lateinit var translateButton: Button
    private lateinit var captureButton: Button
    private lateinit var autoTranslateButton: Button
    private var captureService: ScreenCaptureService.LocalBinder? = null
    private var captureBound = false
    private val captureOcrRunning = AtomicBoolean(false)
    private val pendingCaptureFrame = AtomicReference<CaptureFrame?>(null)
    private val captureLock = Any()
    private val captureConnection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ScreenCaptureService.LocalBinder ?: return
            captureService = binder
            binder.setListener(object : ScreenCaptureService.FrameListener {
                override fun onFrame(
                    bitmap: Bitmap,
                    capturedAtMillis: Long,
                    screenWidth: Int,
                    screenHeight: Int,
                    roiLeft: Int,
                    roiTop: Int,
                ) {
                    enqueueCaptureFrame(CaptureFrame(bitmap, screenWidth, screenHeight, roiLeft, roiTop))
                }
                override fun onCaptureStopped(reason: String) {
                    postUi {
                        status.text = reason
                        captureButton.text = "Iniciar captura continua"
                        captureButton.isEnabled = modelsReady
                        captureService = null
                        if (captureBound) {
                            try { unbindService(this@MainActivity.captureConnection) } catch (_: IllegalArgumentException) { }
                            captureBound = false
                        }
                    }
                }
            })
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            captureService = null
            captureBound = false
        }
    }
    private var lastOcrResult: OcrResult? = null
    @Volatile private var modelsReady = false
    @Volatile private var translationReady = false
    private var translationEngine: LlamaTranslationEngine? = null
    private val translationModelFile by lazy { File(filesDir, "models/active-model.gguf") }
    @Volatile private var destroyed = false
    // Accessed only on the single worker thread, including the queued close in onDestroy().
    private var paddleEngine: PaddleOcrEngine? = null
    private val modelRoot by lazy { File(filesDir, "paddleocr-models") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val title = TextView(this).apply {
            text = "Chaldea OCR · PaddleOCR"
            textSize = 22f
        }
        status = TextView(this).apply {
            text = "Preparando modelos japoneses…"
            textSize = 15f
            setPadding(0, 16, 0, 16)
        }
        chooseButton = Button(this).apply {
            text = "Elegir captura de FGO"
            isEnabled = false
            setOnClickListener { openImagePicker() }
        }
        output = TextView(this).apply {
            text = "El resultado del OCR aparecerá aquí."
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(0, 16, 0, 16)
        }
        captureButton = Button(this).apply {
            text = "Iniciar captura continua"
            isEnabled = false
            setOnClickListener {
                if (captureBound) {
                    captureService?.stop()
                    if (captureService == null) status.text = "Preparando la parada de captura…"
                } else {
                    requestScreenCapture()
                }
            }
        }
        autoTranslateButton = Button(this).apply {
            text = "Traducción automática: activada"
            setOnClickListener {
                autoTranslateEnabled = !autoTranslateEnabled
                text = if (autoTranslateEnabled) "Traducción automática: activada" else "Traducción automática: pausada"
                if (!autoTranslateEnabled) {
                    pendingTranslation.set(null)
                    pendingTranslationFuture?.cancel(false)
                    lastScheduledFingerprint = ""
                    lastTranslatedFingerprint = ""
                    captureService?.hideTranslation()
                } else if (captureBound) {
                    lastOcrResult?.let(::scheduleAutomaticTranslation)
                }
            }
        }
        configureTranslatorButton = Button(this).apply {
            text = "Importar modelo GGUF"
            setOnClickListener { pickTranslationModel() }
        }
        translateButton = Button(this).apply {
            text = "Traducir texto reconocido"
            isEnabled = false
            setOnClickListener { translateLastResult() }
        }
        root.addView(title)
        root.addView(status)
        root.addView(chooseButton)
        root.addView(captureButton)
        root.addView(autoTranslateButton)
        root.addView(importModelButton)
        root.addView(translateButton)
        val scroll = ScrollView(this)
        scroll.addView(output)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(root)

        prepareModels()
    }

    private fun prepareModels() {
        worker.execute {
            try {
                val base = "https://huggingface.co/"
                downloadVerified(
                    base + "PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/28fe5895c24fd108c19eb3e8479f4ab385fbfc62/inference.onnx",
                    File(modelRoot, "det/inference.onnx"),
                    "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e",
                )
                downloadVerified(
                    base + "PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.onnx",
                    File(modelRoot, "rec/inference.onnx"),
                    "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
                )
                downloadVerified(
                    base + "PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.yml",
                    File(modelRoot, "rec/inference.yml"),
                    "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1",
                )
                PaddleModelFiles(modelRoot).validate()
                modelsReady = true
                val savedModel = getSharedPreferences("chaldea_local", MODE_PRIVATE).getString("model_path", null)
                if (savedModel != null && File(savedModel).isFile) {
                    runCatching {
                        val engine = LlamaTranslationEngine(this)
                        engine.load(File(savedModel))
                        translationEngine?.close()
                        translationEngine = engine
                        translationReady = true
                    }.onFailure { error ->
                        postUi { status.text = "OCR listo. No se pudo cargar el modelo guardado: " + (error.message ?: "error") }
                    }
                }
                postUi {
                    status.text = if (translationReady) "OCR y traducción local listos."
                        else "OCR listo. Importa un modelo GGUF para activar la traducción local."
                    chooseButton.isEnabled = true
                    captureButton.isEnabled = true
                    translateButton.isEnabled = translationReady
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "No se pudieron preparar los modelos: " +
                        (error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    private fun downloadVerified(url: String, destination: File, expectedSha256: String) {
        if (destination.isFile && sha256(destination) == expectedSha256) return
        val parent = destination.parentFile ?: error("Ruta de modelo inválida.")
        if (!parent.isDirectory) {
            check(parent.mkdirs() && parent.isDirectory) { "No se pudo crear el directorio del modelo." }
        }
        val temporary = File(destination.parentFile, destination.name + ".download")
        temporary.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Descarga HTTP " + connection.responseCode + " para " + destination.name
            }
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.buffered().use { input ->
                FileOutputStream(temporary).buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        out.write(buffer, 0, count)
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual == expectedSha256) { "SHA-256 incorrecto para " + destination.name }
            // Replace the verified cache entry in one filesystem operation. Do not
            // delete a previously valid model before the new file is ready.
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openImagePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        startActivityForResult(intent, PICK_IMAGE)
    }

    @Deprecated("Uses the simple Activity result callback for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY) {
            if (Build.VERSION.SDK_INT >= 23 && Settings.canDrawOverlays(this)) {
                launchScreenCaptureConsent()
            } else {
                status.text = "Permiso de ventana flotante no concedido."
            }
            return
        }
        if (requestCode == REQUEST_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                status.text = "Permiso de captura cancelado."
                return
            }
            startContinuousCapture(resultCode, data)
            return
        }
        if (requestCode == PICK_MODEL) {
            if (resultCode == RESULT_OK) data?.data?.let(::importTranslationModel)
            return
        }
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (!modelsReady || destroyed) return
        chooseButton.isEnabled = false
        status.text = "Reconociendo texto japonés…"
        worker.execute {
            var bitmap: Bitmap? = null
            try {
                val image = decodeBitmap(uri)
                bitmap = image
                val engine = paddleEngine ?: PaddleOcrEngine(PaddleModelFiles(modelRoot)).also {
                    paddleEngine = it
                }
                val result = engine.recognize(
                    OcrInput(image),
                    OcrOptions(
                        languageTags = listOf("ja"),
                        maxRegions = 256,
                        writingDirection = OcrWritingDirection.HORIZONTAL,
                    ),
                )
                val groups = GameTextLayout.group(result)
                val groupLines = groups.flatMap { group ->
                    val heading = when (group.kind) {
                        GameTextKind.DIALOGUE -> "DIÁLOGO"
                        GameTextKind.LOCATION -> "LUGARES / HISTORIA"
                        GameTextKind.UI -> "INTERFAZ"
                        GameTextKind.OTHER -> "OTRO / REVISAR"
                    }
                    listOf("[$heading · ${group.regions.size}]") +
                        group.regions.mapIndexed { index, region ->
                            "  ${index + 1}. ${region.text}  [" +
                                region.bounds.left + "," + region.bounds.top +
                                " - " + region.bounds.right + "," + region.bounds.bottom + "]"
                        }
                }
                val report = "Imagen: " + result.imageWidth + " × " + result.imageHeight +
                    "\nRegiones: " + result.regions.size +
                    "\nGrupos: " + groups.size +
                    "\nTiempo OCR: " + (result.processingTimeMillis ?: -1) + " ms" +
                    "\nMotor: " + result.engineId + "\n\n" +
                    if (groupLines.isEmpty()) "(No se detectó texto.)" else groupLines.joinToString("\n")
                postUi {
                    lastOcrResult = result
                    status.text = "Reconocimiento terminado."
                    output.text = report
                    chooseButton.isEnabled = true
                    translateButton.isEnabled = translationReady
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "Error OCR: " + (error.message ?: error.javaClass.simpleName)
                    chooseButton.isEnabled = true
                }
            } finally {
                bitmap?.recycle()
            }
        }
    }


    private fun requestScreenCapture() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            status.text = "Concede permiso para mostrar la traducción flotante."
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            startActivityForResult(intent, REQUEST_OVERLAY)
            return
        }
        launchScreenCaptureConsent()
    }

    private fun launchScreenCaptureConsent() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    private fun startContinuousCapture(resultCode: Int, data: Intent) {
        val intent = Intent(this, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            captureBound = bindService(intent, captureConnection, BIND_AUTO_CREATE)
            check(captureBound) { "No se pudo enlazar el servicio de captura." }
            captureButton.text = "Detener captura continua"
            captureButton.isEnabled = true
            status.text = "Captura activa. Solo se analiza la región inferior cuando cambia."
        } catch (error: Exception) {
            stopService(Intent(this, ScreenCaptureService::class.java))
            status.text = "No se pudo iniciar la captura: " + (error.message ?: error.javaClass.simpleName)
            captureButton.text = "Iniciar captura continua"
            captureButton.isEnabled = modelsReady
        }
    }

    private fun enqueueCaptureFrame(frame: CaptureFrame) {
        synchronized(captureLock) {
            if (destroyed) {
                frame.bitmap.recycle()
                return
            }
            pendingCaptureFrame.getAndSet(frame)?.bitmap?.recycle()
            if (captureOcrRunning.compareAndSet(false, true)) {
                runCatching { worker.execute { drainCaptureFrames() } }
                    .onFailure {
                        captureOcrRunning.set(false)
                        pendingCaptureFrame.getAndSet(null)?.bitmap?.recycle()
                    }
            }
        }
    }

    private fun drainCaptureFrames() {
        try {
            while (!destroyed) {
                val frame = pendingCaptureFrame.getAndSet(null) ?: break
                try {
                    val engine = paddleEngine ?: PaddleOcrEngine(PaddleModelFiles(modelRoot)).also { paddleEngine = it }
                    val roiResult = engine.recognize(
                        OcrInput(frame.bitmap),
                        OcrOptions(
                            languageTags = listOf("ja"),
                            maxRegions = 256,
                            writingDirection = OcrWritingDirection.HORIZONTAL,
                        ),
                    )
                    val dialogueCandidates = roiResult.regions.filter { region ->
                        GameTextLayout.classify(region, roiResult.imageWidth, roiResult.imageHeight) != GameTextKind.UI
                    }
                    val blocks = DialogueBlockAssembler.assemble(
                        dialogueCandidates,
                        roiResult.imageWidth,
                        roiResult.imageHeight,
                    )
                    val screenRegions = ScreenCoordinateMapper.toScreen(
                        regions = blocks.map { it.region },
                        roiLeft = frame.roiLeft,
                        roiTop = frame.roiTop,
                        screenWidth = frame.screenWidth,
                        screenHeight = frame.screenHeight,
                    )
                    val screenResult = OcrResult(
                        imageWidth = frame.screenWidth,
                        imageHeight = frame.screenHeight,
                        regions = screenRegions,
                        engineId = roiResult.engineId,
                        processingTimeMillis = roiResult.processingTimeMillis,
                    )
                    val report = buildString {
                        append("Captura FGO · ").append(frame.screenWidth).append(" × ").append(frame.screenHeight)
                        append("\nRegiones OCR: ").append(roiResult.regions.size)
                        append("\nBloques de diálogo: ").append(screenRegions.size)
                        append("\nOCR: ").append(roiResult.processingTimeMillis ?: -1).append(" ms")
                        append("\nCoordenadas: pantalla completa")
                        append("\n\n")
                        if (screenRegions.isEmpty()) append("(No se detectó diálogo.)")
                        else screenRegions.forEachIndexed { index, region ->
                            append("BLOQUE ").append(index + 1).append("\n")
                            append(region.text).append("\n")
                            append("[x=").append(region.bounds.left).append("..").append(region.bounds.right)
                                .append(", y=").append(region.bounds.top).append("..").append(region.bounds.bottom)
                                .append("]\n\n")
                        }
                    }
                    postUi {
                        lastOcrResult = screenResult
                        output.text = report
                        status.text = if (screenRegions.isEmpty()) {
                            "Sin diálogo nuevo en la región capturada."
                        } else {
                            "Diálogo detectado. Traducción automática en curso…"
                        }
                        translateButton.isEnabled = translatorApiKey().isNotBlank() && screenRegions.isNotEmpty()
                    }
                    if (screenRegions.isEmpty()) {
                        lastScheduledFingerprint = ""
                        lastTranslatedFingerprint = ""
                        pendingTranslation.set(null)
                        pendingTranslationFuture?.cancel(false)
                        postUi { captureService?.hideTranslation() }
                    } else {
                        scheduleAutomaticTranslation(screenResult)
                    }
                } catch (error: Exception) {
                    postUi { status.text = "Error OCR en captura: " + (error.message ?: error.javaClass.simpleName) }
                } finally {
                    frame.bitmap.recycle()
                }
            }
        } finally {
            captureOcrRunning.set(false)
            if (!destroyed && pendingCaptureFrame.get() != null && captureOcrRunning.compareAndSet(false, true)) {
                runCatching { worker.execute { drainCaptureFrames() } }
                    .onFailure {
                        captureOcrRunning.set(false)
                        pendingCaptureFrame.getAndSet(null)?.bitmap?.recycle()
                    }
            }
        }
    }

    private fun scheduleAutomaticTranslation(result: OcrResult) {
        if (!autoTranslateEnabled) return
        val key = translatorApiKey()
        if (key.isBlank()) {
            postUi { status.text = "OCR listo. Configura ChaldeaTranslator para activar la traducción automática." }
            return
        }
        val source = result.regions.joinToString("\n") { it.text.trim() }
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        if (fingerprint == lastTranslatedFingerprint || fingerprint == lastScheduledFingerprint) return

        lastScheduledFingerprint = fingerprint
        pendingTranslation.set(TranslationRequest(result, fingerprint))
        pendingTranslationFuture?.cancel(false)
        pendingTranslationFuture = translationScheduler.schedule({
            val request = pendingTranslation.getAndSet(null) ?: return@schedule
            try {
                val translated = ChaldeaTranslatorClient().translateDetailed(request.result, key)
                if (autoTranslateEnabled && request.fingerprint == lastScheduledFingerprint) {
                    lastTranslatedFingerprint = request.fingerprint
                    postUi {
                        if (autoTranslateEnabled && request.fingerprint == lastScheduledFingerprint) {
                            captureService?.showTranslation(translated)
                            status.text = "Traducción actualizada · ${translated.size} bloques."
                        }
                    }
                }
            } catch (error: Exception) {
                if (request.fingerprint == lastScheduledFingerprint) {
                    lastScheduledFingerprint = ""
                    postUi {
                        status.text = "Error de traducción automática: " +
                            (error.message ?: error.javaClass.simpleName)
                    }
                }
            }
        }, 500, TimeUnit.MILLISECONDS)
    }

    private fun translatorApiKey(): String =
        getSharedPreferences("chaldea_translator", MODE_PRIVATE).getString("api_key", "").orEmpty()

    private fun configureTranslator() {
        val input = EditText(this).apply {
            hint = "Clave X-API-Key de Termux"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(translatorApiKey())
        }
        AlertDialog.Builder(this)
            .setTitle("Conectar ChaldeaTranslator")
            .setMessage(
                "Inicia ChaldeaTranslator en Termux (API local en 127.0.0.1:8000) " +
                    "y pega aquí la clave guardada en ~/.config/chaldeatranslator/api.key. " +
                    "La clave se guarda solo en las preferencias privadas de esta app."
            )
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Borrar clave") { _, _ ->
                getSharedPreferences("chaldea_translator", MODE_PRIVATE).edit().remove("api_key").apply()
                pendingTranslation.set(null)
                pendingTranslationFuture?.cancel(false)
                lastScheduledFingerprint = ""
                lastTranslatedFingerprint = ""
                captureService?.hideTranslation()
                translateButton.isEnabled = false
            }
            .setPositiveButton("Guardar") { _, _ ->
                val key = input.text.toString().trim()
                getSharedPreferences("chaldea_translator", MODE_PRIVATE)
                    .edit().putString("api_key", key).apply()
                pendingTranslation.set(null)
                pendingTranslationFuture?.cancel(false)
                lastScheduledFingerprint = ""
                lastTranslatedFingerprint = ""
                translateButton.isEnabled = key.isNotBlank() && lastOcrResult != null
                status.text = if (key.isBlank()) "Clave borrada." else "ChaldeaTranslator configurado."
                if (key.isNotBlank() && autoTranslateEnabled && captureBound) {
                    lastOcrResult?.let(::scheduleAutomaticTranslation)
                }
            }
            .show()
    }

    private fun translateLastResult() {
        val result = lastOcrResult ?: run {
            status.text = "Primero reconoce una captura."
            return
        }
        val key = translatorApiKey()
        if (key.isBlank()) {
            configureTranslator()
            return
        }
        translateButton.isEnabled = false
        status.text = "Traduciendo regiones con ChaldeaTranslator local…"
        worker.execute {
            try {
                val blocks = ChaldeaTranslatorClient().translateDetailed(result, key)
                val translated = blocks.joinToString("\n\n") { it.translation }
                postUi {
                    status.text = "Traducción terminada."
                    output.text = translated
                    if (captureBound) captureService?.showTranslation(blocks)
                    translateButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "Error de traducción: " +
                        (error.message ?: error.javaClass.simpleName)
                    translateButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            }
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = contentResolver.openInputStream(uri) ?: error("No se pudo abrir la imagen.")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "La imagen no tiene dimensiones válidas." }

        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_DECODE_DIMENSION) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: error("No se pudo decodificar la imagen.")
    }

    private fun postUi(action: () -> Unit) {
        if (destroyed) return
        runOnUiThread {
            if (!destroyed && !isFinishing) action()
        }
    }

    override fun onDestroy() {
        synchronized(captureLock) {
            destroyed = true
            pendingCaptureFrame.getAndSet(null)?.bitmap?.recycle()
        }
        captureService?.setListener(null)
        captureService?.stop()
        stopService(Intent(this, ScreenCaptureService::class.java))
        if (captureBound) {
            runCatching { unbindService(captureConnection) }
            captureBound = false
        }
        // Queue native cleanup behind any active recognition so sessions are
        // never closed while ONNX Runtime is using them.
        worker.execute {
            paddleEngine?.close()
            paddleEngine = null
        }
        pendingTranslation.set(null)
        pendingTranslationFuture?.cancel(true)
        translationScheduler.shutdownNow()
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val PICK_IMAGE = 42
        private const val PICK_MODEL = 45
        private const val REQUEST_CAPTURE = 43
        private const val REQUEST_OVERLAY = 44
        private const val MAX_DECODE_DIMENSION = 4096
    }
}
