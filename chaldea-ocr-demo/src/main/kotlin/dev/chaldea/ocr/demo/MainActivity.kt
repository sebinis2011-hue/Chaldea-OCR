package dev.chaldea.ocr.demo

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.PowerManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrResult
import dev.chaldea.ocr.OcrWritingDirection
import dev.chaldea.translation.GgufModelStore
import dev.chaldea.translation.NativeLlamaEngine
import dev.chaldea.translation.FateGlossary
import dev.chaldea.translation.TranslationContentType
import dev.chaldea.translation.TranslationPromptBuilder
import dev.chaldea.translation.TranslationValidator
import dev.chaldea.ocr.paddle.PaddleModelFiles
import dev.chaldea.ocr.paddle.PaddleOcrEngine
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var chooseButton: Button
    private lateinit var importModelButton: Button
    private lateinit var translateButton: Button
    private lateinit var benchmarkButton: Button
    private lateinit var fidelityButton: Button
    private var lastOcrResult: OcrResult? = null
    private var lastImageFile: File? = null
    private var lastImageSha256: String = ""
    @Volatile private var lastTranslation: String = ""
    @Volatile private var lastTranslationSource: String = ""
    private val modelStore by lazy { GgufModelStore(this) }
    private var localEngine: NativeLlamaEngine? = null
    @Volatile private var selectedModelPath: String? = null
    @Volatile private var modelsReady = false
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
            text = "Preparando modelos de japonés e inglés…"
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
        importModelButton = Button(this).apply {
            text = "Importar modelo GGUF"
            setOnClickListener { openModelPicker() }
        }
        translateButton = Button(this).apply {
            text = "Traducir texto reconocido"
            isEnabled = false
            setOnClickListener { translateLastResult() }
        }
        benchmarkButton = Button(this).apply {
            text = "Comparar hilos CPU (1, 2, 3 y 4)"
            isEnabled = false
            setOnClickListener { benchmarkCpuThreads() }
        }
        fidelityButton = Button(this).apply {
            text = "Revisar fidelidad OCR y traducción"
            isEnabled = false
            setOnClickListener { openFidelityReview() }
        }
        root.addView(title)
        root.addView(status)
        root.addView(chooseButton)
        root.addView(importModelButton)
        root.addView(translateButton)
        root.addView(benchmarkButton)
        root.addView(fidelityButton)
        root.addView(output)
        // Keep every action reachable on short Android screens. The previous
        // layout scrolled only the report, which could push the new review
        // action below the visible area on compact devices.
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(root)
        }
        setContentView(scroll)

        selectedModelPath = modelStore.selectedModelPath()
        status.text = if (selectedModelPath == null) {
            "Importa un modelo GGUF para habilitar la traducción local."
        } else {
            "Modelo GGUF guardado. Se cargará cuando traduzcas."
        }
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
                postUi {
                    status.text = "Modelos PP-OCRv6-small listos. Selecciona una captura."
                    chooseButton.isEnabled = true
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
            if (destination.exists()) {
                check(destination.delete()) { "No se pudo reemplazar " + destination.name }
            }
            check(temporary.renameTo(destination)) { "No se pudo guardar " + destination.name }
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

    private fun openModelPicker() {
        startActivityForResult(modelStore.createOpenDocumentIntent(), PICK_MODEL)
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
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == PICK_MODEL) {
            status.text = "Importando modelo GGUF al almacenamiento privado…"
            importModelButton.isEnabled = false
            worker.execute {
                try {
                    val model = modelStore.importFrom(uri)
                    selectedModelPath = model.path
                    postUi {
                        status.text = "Modelo importado: " + model.name + " (" + (model.sizeBytes / (1024 * 1024)) + " MiB). Se cargará al traducir."
                        importModelButton.isEnabled = true
                        translateButton.isEnabled = lastOcrResult != null
                        benchmarkButton.isEnabled = lastOcrResult != null
                    }
                } catch (error: Exception) {
                    postUi {
                        status.text = "Error al importar GGUF: " + (error.message ?: error.javaClass.simpleName)
                        importModelButton.isEnabled = true
                    }
                }
            }
            return
        }
        if (requestCode != PICK_IMAGE) return
        if (!modelsReady || destroyed) return
        chooseButton.isEnabled = false
        fidelityButton.isEnabled = false
        lastOcrResult = null
        lastTranslation = ""
        lastTranslationSource = ""
        translateButton.isEnabled = false
        benchmarkButton.isEnabled = false
        status.text = "Reconociendo texto japonés e inglés…"
        worker.execute {
            var bitmap: Bitmap? = null
            try {
                val sourceFile = copyImageToPrivate(uri)
                lastImageFile = sourceFile
                lastImageSha256 = sha256(sourceFile)
                lastTranslation = ""
                val image = decodeBitmap(sourceFile)
                bitmap = image
                // Do not keep the 2B GGUF resident while ONNX Runtime performs OCR.
                localEngine?.unloadModel()
                val engine = paddleEngine ?: PaddleOcrEngine(PaddleModelFiles(modelRoot)).also {
                    paddleEngine = it
                }
                val result = engine.recognize(
                    OcrInput(image),
                    OcrOptions(
                        languageTags = listOf("ja", "en"),
                        maxRegions = 256,
                        writingDirection = OcrWritingDirection.HORIZONTAL,
                    ),
                )
                val groups = GameTextLayout.group(result)
                val groupLines = groups.flatMap { group ->
                    val heading = when (group.kind) {
                        GameTextKind.SPEAKER -> "PERSONAJE"
                        GameTextKind.DIALOGUE -> "DIÁLOGO"
                        GameTextKind.LOCATION -> "LUGARES / HISTORIA"
                        GameTextKind.UI -> "INTERFAZ"
                        GameTextKind.OTHER -> "OTRO / REVISAR"
                    }
                    listOf("[$heading · ${group.regions.size}]") +
                        group.regions.mapIndexed { index, region ->
                            "  ${index + 1}. ${region.text} [confianza " +
                                (region.confidence?.let {
                                    String.format(java.util.Locale.US, "%.3f", it)
                                } ?: "N/D") +
                                "] [" + region.bounds.left + "," + region.bounds.top +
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
                    fidelityButton.isEnabled = true
                    status.text = "Reconocimiento terminado."
                    output.text = report
                    chooseButton.isEnabled = true
                    translateButton.isEnabled = selectedModelPath != null
                    benchmarkButton.isEnabled = selectedModelPath != null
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


    private fun translateLastResult() {
        val result = lastOcrResult ?: run { status.text = "Primero reconoce una captura."; return }
        val modelPath = selectedModelPath ?: modelStore.selectedModelPath() ?: run {
            status.text = "Primero importa un modelo GGUF."; return
        }
        translateButton.isEnabled = false
        benchmarkButton.isEnabled = false
        importModelButton.isEnabled = false
        chooseButton.isEnabled = false
        status.text = "Cargando motor local y traduciendo regiones…"
        worker.execute {
            try {
                // OCR output is already copied into OcrResult. Release ONNX/OpenCV
                // sessions before loading the 2B GGUF to avoid overlapping memory peaks.
                paddleEngine?.close()
                paddleEngine = null
                val glossary = FateGlossary.fromAssets(assets)
                val engine = localEngine ?: NativeLlamaEngine().also { localEngine = it }
                val loadStartedAt = System.currentTimeMillis()
                if (!engine.isModelLoaded) engine.loadModel(modelPath, contextSize = 2048, threads = DEFAULT_INFERENCE_THREADS) { percent ->
                    postUi { status.text = "Cargando GGUF local… $percent%" }
                }
                val loadMillis = System.currentTimeMillis() - loadStartedAt
                val selected = result.regions.filter { it.text.isNotBlank() }.take(MAX_TRANSLATION_REGIONS)
                require(selected.isNotEmpty()) { "El OCR no produjo texto para traducir." }

                // Translate the screenshot as one dialogue block. The previous
                // implementation repeated the long instruction/glossary prompt
                // for every OCR region, multiplying prompt-prefill latency.
                val numberedSource = selected.mapIndexed { index, region ->
                    "${index + 1}. ${region.text}"
                }.joinToString("\n")
                val prompt = TranslationPromptBuilder.buildForIndexTranslate(
                    source = numberedSource,
                    glossary = glossary,
                    contentType = TranslationContentType.DIALOGUE,
                )
                lastTranslationSource = numberedSource
                val sourceCharacters = numberedSource.codePointCount(0, numberedSource.length)
                val tokenBudget = (sourceCharacters * 1.2 + selected.size * 10 + 32)
                    .toInt().coerceIn(96, MAX_BATCH_OUTPUT_TOKENS)
                postUi {
                    status.text = "Modelo listo (${loadMillis} ms). Traduciendo ${selected.size} líneas en un solo bloque…"
                    output.text = "Motor local preparado.\nCarga del modelo: ${loadMillis} ms\nLíneas: ${selected.size}\nGenerando traducción…"
                }
                val generationStartedAt = System.currentTimeMillis()
                val translated = engine.generate(
                    prompt,
                    maxTokens = tokenBudget,
                    temperature = 0f,
                    onProgress = { phase, completed, total ->
                        postUi {
                            if (phase == "prefill") {
                                status.text = "Procesando contexto local… $completed/$total tokens"
                                output.text = "Preparando el contexto del modelo…\n$completed de $total tokens procesados."
                            } else {
                                status.text = "Generando traducción… $completed/$total tokens"
                            }
                        }
                    },
                    onPartialText = { partial ->
                        postUi {
                            status.text = "Traduciendo…"
                            output.text = "Traducción en curso:\n" + partial
                        }
                    },
                ).trim()
                val generationMillis = System.currentTimeMillis() - generationStartedAt
                val nativeMetrics = engine.lastMetrics()
                val promptTokens = nativeMetrics.getOrElse(0) { 0L }
                val outputTokens = nativeMetrics.getOrElse(1) { 0L }
                val prefillMillis = nativeMetrics.getOrElse(2) { 0L }
                val firstTokenMillis = nativeMetrics.getOrElse(3) { -1L }
                val nativeGenerationMillis = nativeMetrics.getOrElse(4) { 0L }
                val inferenceThreads = nativeMetrics.getOrElse(5) { 0L }
                val stopReason = nativeMetrics.getOrElse(6) { 0L }
                val tokensPerSecond = if (nativeGenerationMillis > 0L) {
                    outputTokens * 1000.0 / nativeGenerationMillis
                } else 0.0
                val prefillTokensPerSecond = if (prefillMillis > 0L) {
                    promptTokens * 1000.0 / prefillMillis
                } else 0.0
                require(translated.isNotBlank()) {
                    "El motor local terminó sin devolver texto. Revisa el modelo GGUF y el registro nativo."
                }
                val validation = TranslationValidator.validate(numberedSource, translated, glossary)
                val report = buildString {
                    append("ChaldeaTranslator · ejecución local llama.cpp")
                    append("\nModelo: ").append(modelPath.substringAfterLast('/'))
                    append("\nLíneas de origen: ").append(selected.size)
                    append("\nCarga del modelo: ").append(loadMillis).append(" ms")
                    append("\nGeneración total: ").append(generationMillis).append(" ms")
                    append("\nTokens máximos: ").append(tokenBudget)
                    append("\nTokens de entrada (prompt): ").append(promptTokens)
                    append("\nTokens generados: ").append(outputTokens)
                    append("\nPrefill del prompt: ").append(prefillMillis).append(" ms")
                    append("\nVelocidad de prefill: ").append(String.format(java.util.Locale.US, "%.2f tok/s", prefillTokensPerSecond))
                    append("\nPrimer token: ").append(firstTokenMillis).append(" ms")
                    append("\nDecode llama.cpp: ").append(nativeGenerationMillis).append(" ms")
                    append("\nVelocidad de generación: ").append(String.format(java.util.Locale.US, "%.2f tok/s", tokensPerSecond))
                    append("\nHilos CPU: ").append(inferenceThreads)
                    append("\nFinalización: ").append(
                        when (stopReason) {
                            1L -> "EOS del modelo"
                            2L -> "límite de tokens alcanzado"
                            3L -> "fallo durante decode"
                            else -> "sin datos"
                        }
                    )
                    append("\n\nTraducción:\n").append(translated)
                    append("\n\nRegiones OCR:")
                    selected.forEachIndexed { index, region ->
                        append("\n").append(index + 1).append(". [")
                            .append(region.bounds.left).append(",").append(region.bounds.top)
                            .append(" - ").append(region.bounds.right).append(",").append(region.bounds.bottom)
                            .append("] [confianza ")
                            .append(region.confidence?.let {
                                String.format(java.util.Locale.US, "%.3f", it)
                            } ?: "N/D")
                            .append("] ").append(region.text)
                    }
                    if (validation.errors.isNotEmpty()) append("\n\n⚠ Errores: ").append(validation.errors.joinToString("; "))
                    if (validation.warnings.isNotEmpty()) append("\nAvisos: ").append(validation.warnings.joinToString("; "))
                }
                postUi {
                    lastTranslation = translated
                    fidelityButton.isEnabled = lastImageFile?.isFile == true
                    status.text = "Traducción local terminada."
                    output.text = report
                    translateButton.isEnabled = true
                    benchmarkButton.isEnabled = true
                    importModelButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "Error de traducción local: " + (error.message ?: error.javaClass.simpleName)
                    translateButton.isEnabled = true
                    benchmarkButton.isEnabled = true
                    importModelButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            }
        }
    }

    /**
     * Repeats the 1-vs-2 thread comparison in a balanced order.
     * The model is reloaded only when the thread count changes.
     */
    private fun benchmarkCpuThreads() {
        val result = lastOcrResult ?: run { status.text = "Primero reconoce una captura."; return }
        val modelPath = selectedModelPath ?: modelStore.selectedModelPath() ?: run {
            status.text = "Primero importa un modelo GGUF."; return
        }
        val selected = result.regions.filter { it.text.isNotBlank() }.take(MAX_TRANSLATION_REGIONS)
        if (selected.isEmpty()) {
            status.text = "El OCR no produjo texto para comparar."
            return
        }

        benchmarkButton.isEnabled = false
        translateButton.isEnabled = false
        importModelButton.isEnabled = false
        chooseButton.isEnabled = false
        status.text = "Preparando benchmark repetido CPU…"
        worker.execute {
            val engine = localEngine ?: NativeLlamaEngine().also { localEngine = it }
            var activeThreads = DEFAULT_INFERENCE_THREADS
            val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
            fun readThermalStatus(): Int {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    powerManager?.currentThermalStatus ?: -1
                } else {
                    -1
                }
            }
            data class CpuSample(
                val threads: Int, val tokPerSecond: Double, val decodeMillis: Long,
                val prefillMillis: Long, val firstTokenMillis: Long, val loadMillis: Long,
                val outputTokens: Long, val thermalBefore: Int, val thermalAfter: Int,
                val output: String, val stopReason: Long,
            )
            try {
                paddleEngine?.close()
                paddleEngine = null
                val glossary = FateGlossary.fromAssets(assets)
                val numberedSource = selected.mapIndexed { index, region ->
                    "${index + 1}. ${region.text}"
                }.joinToString("\n")
                val prompt = TranslationPromptBuilder.buildForIndexTranslate(
                    source = numberedSource,
                    glossary = glossary,
                    contentType = TranslationContentType.DIALOGUE,
                )
                val sourceCharacters = numberedSource.codePointCount(0, numberedSource.length)
                val tokenBudget = (sourceCharacters * 1.2 + selected.size * 10 + 32)
                    .toInt().coerceIn(96, MAX_BATCH_OUTPUT_TOKENS)

                // Balanced sequence: 1, 2, 2, 1, 1, 2. Three samples each.
                val threadOrder = listOf(1, 2, 2, 1, 1, 2)
                val samples = mutableListOf<CpuSample>()
                var referencePromptTokens = -1L

                threadOrder.forEachIndexed { index, threads ->
                    postUi {
                        status.text = "Benchmark ${index + 1}/${threadOrder.size}: ${threads} hilo(s)…"
                        output.text = "Prueba repetida 1 vs. 2 hilos.\n" +
                            "Se harán seis traducciones con el mismo prompt.\n" +
                            "No cierres la aplicación mientras se ejecuta."
                    }

                    var loadMillis = 0L
                    if (!engine.isModelLoaded || activeThreads != threads) {
                        val loadStartedAt = System.currentTimeMillis()
                        engine.loadModel(modelPath, contextSize = 2048, threads = threads) { percent ->
                            postUi { status.text = "Cargando modelo para ${threads} hilo(s)… ${percent}%" }
                        }
                        loadMillis = System.currentTimeMillis() - loadStartedAt
                        activeThreads = threads
                    }

                    val thermalBefore = readThermalStatus()
                    val translated = engine.generate(
                        prompt, maxTokens = tokenBudget, temperature = 0f,
                        onProgress = { phase, completed, total ->
                            postUi {
                                status.text = if (phase == "prefill") {
                                    "Benchmark ${threads} hilo(s) · contexto ${completed}/${total}"
                                } else {
                                    "Benchmark ${threads} hilo(s) · generación ${completed}/${total}"
                                }
                            }
                        },
                        onPartialText = { },
                    ).trim()
                    val thermalAfter = readThermalStatus()
                    val metrics = engine.lastMetrics()
                    val promptTokens = metrics.getOrElse(0) { 0L }
                    val outputTokens = metrics.getOrElse(1) { 0L }
                    val prefillMillis = metrics.getOrElse(2) { 0L }
                    val firstTokenMillis = metrics.getOrElse(3) { -1L }
                    val decodeMillis = metrics.getOrElse(4) { 0L }
                    val actualThreads = metrics.getOrElse(5) { threads.toLong() }.toInt()
                    val stopReason = metrics.getOrElse(6) { 0L }
                    val tokPerSecond = if (decodeMillis > 0L) outputTokens * 1000.0 / decodeMillis else 0.0

                    if (referencePromptTokens < 0L) referencePromptTokens = promptTokens
                    check(promptTokens == referencePromptTokens) {
                        "El número de tokens de entrada cambió entre pruebas."
                    }
                    check(actualThreads == threads) {
                        "El motor informó ${actualThreads} hilos cuando se solicitaron ${threads}."
                    }
                    check(translated.isNotBlank()) { "La prueba con ${threads} hilo(s) no devolvió texto." }
                    check(stopReason != 3L) { "Falló el decode con ${threads} hilo(s)." }

                    samples += CpuSample(
                        threads, tokPerSecond, decodeMillis, prefillMillis, firstTokenMillis,
                        loadMillis, outputTokens, thermalBefore, thermalAfter, translated, stopReason,
                    )
                }

                fun median(values: List<Double>): Double {
                    val sorted = values.sorted()
                    if (sorted.isEmpty()) return 0.0
                    val middle = sorted.size / 2
                    return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0
                    else sorted[middle]
                }
                fun medianLong(values: List<Long>): Long {
                    val sorted = values.sorted()
                    if (sorted.isEmpty()) return 0L
                    val middle = sorted.size / 2
                    return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2L
                    else sorted[middle]
                }
                fun thermalLabel(value: Int): String = when (value) {
                    PowerManager.THERMAL_STATUS_NONE -> "normal"
                    PowerManager.THERMAL_STATUS_LIGHT -> "ligera"
                    PowerManager.THERMAL_STATUS_MODERATE -> "moderada"
                    PowerManager.THERMAL_STATUS_SEVERE -> "severa"
                    PowerManager.THERMAL_STATUS_CRITICAL -> "crítica"
                    PowerManager.THERMAL_STATUS_EMERGENCY -> "emergencia"
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> "apagado"
                    else -> "no disponible"
                }

                val oneThread = samples.filter { it.threads == 1 }
                val twoThreads = samples.filter { it.threads == 2 }
                val medianOne = median(oneThread.map { it.tokPerSecond })
                val medianTwo = median(twoThreads.map { it.tokPerSecond })
                val fasterThreads = if (medianOne >= medianTwo) 1 else 2
                val improvement = if (minOf(medianOne, medianTwo) > 0.0) {
                    (maxOf(medianOne, medianTwo) / minOf(medianOne, medianTwo) - 1.0) * 100.0
                } else 0.0
                val distinctOutputs = samples.map { it.output }.distinct().size

                val report = buildString {
                    append("ChaldeaTranslator · benchmark CPU repetido")
                    append("\nModelo: ").append(modelPath.substringAfterLast('/'))
                    append("\nLíneas de origen: ").append(selected.size)
                    append("\nTokens de entrada: ").append(referencePromptTokens)
                    append("\nTokens máximos por ejecución: ").append(tokenBudget)
                    append("\nOrden: 1 → 2 → 2 → 1 → 1 → 2")
                    append("\n\nMEDIANAS (3 ejecuciones por configuración)")
                    append("\n1 hilo: ").append(String.format(java.util.Locale.US, "%.2f tok/s", medianOne))
                    append(" · decode ").append(medianLong(oneThread.map { it.decodeMillis })).append(" ms")
                    append("\n2 hilos: ").append(String.format(java.util.Locale.US, "%.2f tok/s", medianTwo))
                    append(" · decode ").append(medianLong(twoThreads.map { it.decodeMillis })).append(" ms")
                    append("\n\nGanador provisional: ").append(fasterThreads).append(" hilo(s)")
                    append(" · diferencia ").append(String.format(java.util.Locale.US, "%.1f%%", improvement))
                    append("\n\nDETALLE DE CADA EJECUCIÓN")
                    samples.forEachIndexed { sampleIndex, sample ->
                        append("\n").append(sampleIndex + 1).append(". ")
                            .append(sample.threads).append(" hilo(s): ")
                            .append(String.format(java.util.Locale.US, "%.2f tok/s", sample.tokPerSecond))
                            .append(" · decode ").append(sample.decodeMillis).append(" ms")
                            .append(" · prefill ").append(sample.prefillMillis).append(" ms")
                            .append(" · primer token ").append(sample.firstTokenMillis).append(" ms")
                            .append(" · carga ").append(sample.loadMillis).append(" ms")
                            .append(" · salida ").append(sample.outputTokens).append(" tokens")
                            .append(" · térmica ").append(thermalLabel(sample.thermalBefore))
                            .append(" → ").append(thermalLabel(sample.thermalAfter))
                            .append(" · ").append(if (sample.stopReason == 1L) "EOS" else "límite de tokens")
                    }
                    append("\n\nSalidas textuales distintas: ").append(distinctOutputs).append(" de 6.")
                    if (distinctOutputs > 1) append(" Revisa la fidelidad además de la velocidad.")
                    append("\nMisma captura, prompt, contexto 2048 y temperatura 0.")
                    append("\nEl estado térmico no representa grados Celsius ni frecuencia de CPU.")
                    append("\nUna sesión no sustituye pruebas en distintas condiciones.")
                    append("\nEl motor queda en 2 hilos para la siguiente traducción.")
                }
                postUi {
                    status.text = "Benchmark repetido terminado."
                    output.text = report
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "Error en benchmark CPU: " + (error.message ?: error.javaClass.simpleName)
                }
            } finally {
                if (engine.isModelLoaded && activeThreads != DEFAULT_INFERENCE_THREADS) {
                    try {
                        engine.loadModel(modelPath, contextSize = 2048, threads = DEFAULT_INFERENCE_THREADS) { }
                    } catch (_: Exception) { }
                }
                postUi {
                    benchmarkButton.isEnabled = selectedModelPath != null && lastOcrResult != null
                    translateButton.isEnabled = selectedModelPath != null && lastOcrResult != null
                    importModelButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            }
        }
    }

    private fun copyImageToPrivate(uri: Uri): File {
        val directory = File(filesDir, "fidelity-samples").apply {
            check(isDirectory || mkdirs()) { "No se pudo crear el almacenamiento privado de muestras." }
        }
        val target = File(directory, "latest-source-image")
        val temporary = File(directory, "latest-source-image.copying")
        temporary.delete()
        var copied = 0L
        try {
            val input = contentResolver.openInputStream(uri)
                ?: error("No se pudo abrir la captura seleccionada.")
            input.buffered().use { source ->
                FileOutputStream(temporary).buffered().use { destination ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_SOURCE_IMAGE_BYTES) {
                            "La captura supera el límite de 32 MiB para una muestra de revisión."
                        }
                        destination.write(buffer, 0, count)
                    }
                }
            }
            require(copied > 0L) { "La captura está vacía." }
            if (target.exists()) check(target.delete()) { "No se pudo reemplazar la captura anterior." }
            check(temporary.renameTo(target)) { "No se pudo guardar la captura para la revisión." }
            return target
        } finally {
            temporary.delete()
        }
    }

    private fun decodeBitmap(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "La imagen no tiene dimensiones válidas o su formato no es compatible."
        }
        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_DECODE_DIMENSION) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: error("No se pudo decodificar la captura.")
    }

    private fun openFidelityReview() {
        val result = lastOcrResult ?: run {
            status.text = "Primero reconoce una captura."
            return
        }
        val image = lastImageFile?.takeIf { it.isFile } ?: run {
            status.text = "No se encontró la captura guardada para revisar."
            return
        }
        val ocrText = result.regions.joinToString("\n") { it.text }
        startActivity(Intent(this, FidelityReviewActivity::class.java).apply {
            putExtra(FidelityReviewActivity.EXTRA_IMAGE_PATH, image.absolutePath)
            putExtra(FidelityReviewActivity.EXTRA_IMAGE_SHA256, lastImageSha256)
            putExtra(FidelityReviewActivity.EXTRA_OCR_TEXT, ocrText)
            putExtra(FidelityReviewActivity.EXTRA_TRANSLATION, lastTranslation)
            putExtra(FidelityReviewActivity.EXTRA_TRANSLATION_INPUT, lastTranslationSource)
            putExtra(FidelityReviewActivity.EXTRA_OCR_ENGINE, result.engineId)
            putExtra(
                FidelityReviewActivity.EXTRA_TRANSLATOR_MODEL,
                selectedModelPath?.substringAfterLast('/') ?: "",
            )
        })
    }

    private fun postUi(action: () -> Unit) {
        if (destroyed) return
        runOnUiThread {
            if (!destroyed && !isFinishing) action()
        }
    }

    override fun onDestroy() {
        destroyed = true
        // Queue native cleanup behind any active recognition so sessions are
        // never closed while ONNX Runtime is using them.
        worker.execute {
            paddleEngine?.close()
            paddleEngine = null
            localEngine?.close()
            localEngine = null
        }
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val PICK_IMAGE = 42
        private const val PICK_MODEL = 43
        // The Vivo SM4450 has two Cortex-A78 performance cores; avoid
        // spreading this small local model across additional efficiency cores.
        private const val DEFAULT_INFERENCE_THREADS = 2
        private const val MAX_TRANSLATION_REGIONS = 32
        private const val MAX_BATCH_OUTPUT_TOKENS = 256
        private const val MAX_DECODE_DIMENSION = 4096
        private const val MAX_SOURCE_IMAGE_BYTES = 32L * 1024L * 1024L
    }
}
