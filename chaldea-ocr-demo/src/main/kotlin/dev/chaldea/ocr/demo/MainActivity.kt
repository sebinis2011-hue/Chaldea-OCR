package dev.chaldea.ocr.demo

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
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
    private var lastOcrResult: OcrResult? = null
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
        importModelButton = Button(this).apply {
            text = "Importar modelo GGUF"
            setOnClickListener { openModelPicker() }
        }
        translateButton = Button(this).apply {
            text = "Traducir texto reconocido"
            isEnabled = false
            setOnClickListener { translateLastResult() }
        }
        root.addView(title)
        root.addView(status)
        root.addView(chooseButton)
        root.addView(importModelButton)
        root.addView(translateButton)
        val scroll = ScrollView(this)
        scroll.addView(output)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(root)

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
                    translateButton.isEnabled = selectedModelPath != null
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
        importModelButton.isEnabled = false
        chooseButton.isEnabled = false
        status.text = "Cargando motor local y traduciendo regiones…"
        worker.execute {
            try {
                val glossary = FateGlossary.fromAssets(assets)
                val engine = localEngine ?: NativeLlamaEngine().also { localEngine = it }
                if (!engine.isModelLoaded) engine.loadModel(modelPath, contextSize = 2048, threads = 3)
                val selected = result.regions.filter { it.text.isNotBlank() }.take(MAX_TRANSLATION_REGIONS)
                require(selected.isNotEmpty()) { "El OCR no produjo texto para traducir." }
                val translated = mutableListOf<String>()
                val translationStartedAt = System.currentTimeMillis()
                postUi {
                    status.text = "Traduciendo 0/${selected.size} regiones…"
                    output.text = "ChaldeaTranslator · ejecución local llama.cpp\nModelo: ${modelPath.substringAfterLast('/')}\nProgreso: 0/${selected.size}\n\nPreparando traducción…"
                }

                selected.forEachIndexed { index, region ->
                    val regionStartedAt = System.currentTimeMillis()
                    val prompt = TranslationPromptBuilder.build(
                        source = region.text, glossary = glossary,
                        contentType = TranslationContentType.DIALOGUE,
                        context = "Captura de Fate/Grand Order. Conserva nombres propios y terminología oficial.",
                    )
                    // Short lines should not consume the same generation budget as long dialogue.
                    val tokenBudget = (region.text.length * 2 + 40).coerceIn(48, 120)
                    val text = engine.generate(prompt, maxTokens = tokenBudget, temperature = 0f).trim()
                    val validation = TranslationValidator.validate(region.text, text, glossary)
                    translated += buildString {
                        append(index + 1).append(". ").append(region.text)
                        append("\n→ ").append(text.ifBlank { "(sin resultado del motor)" })
                        append("\nCaja: [").append(region.bounds.left).append(",").append(region.bounds.top)
                            .append(" - ").append(region.bounds.right).append(",").append(region.bounds.bottom).append("]")
                        append("\nTiempo: ").append(System.currentTimeMillis() - regionStartedAt).append(" ms")
                        if (validation.errors.isNotEmpty()) append("\n⚠ Errores: ").append(validation.errors.joinToString("; "))
                        if (validation.warnings.isNotEmpty()) append("\nAvisos: ").append(validation.warnings.joinToString("; "))
                    }

                    val partialReport = buildString {
                        append("ChaldeaTranslator · ejecución local llama.cpp")
                        append("\nModelo: ").append(modelPath.substringAfterLast('/'))
                        append("\nProgreso: ").append(translated.size).append("/").append(selected.size)
                        append("\nTiempo total: ").append(System.currentTimeMillis() - translationStartedAt).append(" ms")
                        if (result.regions.count { it.text.isNotBlank() } > MAX_TRANSLATION_REGIONS) {
                            append("\nLímite de esta versión: ").append(MAX_TRANSLATION_REGIONS).append(" regiones")
                        }
                        append("\n\n").append(translated.joinToString("\n\n"))
                    }
                    postUi {
                        status.text = "Traduciendo ${translated.size}/${selected.size} regiones…"
                        output.text = partialReport
                    }
                }

                val report = buildString {
                    append("ChaldeaTranslator · ejecución local llama.cpp")
                    append("\nModelo: ").append(modelPath.substringAfterLast('/'))
                    append("\nRegiones traducidas: ").append(translated.size)
                    append("\nTiempo total: ").append(System.currentTimeMillis() - translationStartedAt).append(" ms")
                    if (result.regions.count { it.text.isNotBlank() } > MAX_TRANSLATION_REGIONS) append(" (límite de esta versión: ").append(MAX_TRANSLATION_REGIONS).append(")")
                    append("\n\n").append(translated.joinToString("\n\n"))
                }
                postUi {
                    status.text = "Traducción local terminada."
                    output.text = report
                    translateButton.isEnabled = true
                    importModelButton.isEnabled = true
                    chooseButton.isEnabled = true
                }
            } catch (error: Exception) {
                postUi {
                    status.text = "Error de traducción local: " + (error.message ?: error.javaClass.simpleName)
                    translateButton.isEnabled = true
                    importModelButton.isEnabled = true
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
        private const val MAX_TRANSLATION_REGIONS = 32
        private const val MAX_DECODE_DIMENSION = 4096
    }
}
