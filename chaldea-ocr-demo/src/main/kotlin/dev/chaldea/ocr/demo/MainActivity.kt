package dev.chaldea.ocr.demo

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.chaldea.ocr.OcrInput
import dev.chaldea.ocr.OcrOptions
import dev.chaldea.ocr.OcrWritingDirection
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
    private var modelsReady = false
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
        root.addView(title)
        root.addView(status)
        root.addView(chooseButton)
        val scroll = ScrollView(this)
        scroll.addView(output)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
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
                    "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"
                )
                downloadVerified(
                    base + "PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.onnx",
                    File(modelRoot, "rec/inference.onnx"),
                    "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634"
                )
                downloadVerified(
                    base + "PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.yml",
                    File(modelRoot, "rec/inference.yml"),
                    "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1"
                )
                PaddleModelFiles(modelRoot).validate()
                modelsReady = true
                runOnUiThread {
                    status.text = "Modelos PP-OCRv6-small listos. Selecciona una captura."
                    chooseButton.isEnabled = true
                }
            } catch (t: Exception) {
                runOnUiThread {
                    status.text = "No se pudieron preparar los modelos: " +
                        (t.message ?: t.javaClass.simpleName)
                }
            }
        }
    }

    private fun downloadVerified(url: String, destination: File, expectedSha256: String) {
        if (destination.isFile && sha256(destination) == expectedSha256) return
        destination.parentFile?.mkdirs()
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
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (!modelsReady) return
        chooseButton.isEnabled = false
        status.text = "Reconociendo texto japonés…"
        worker.execute {
            var bitmap: Bitmap? = null
            try {
                bitmap = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                } ?: error("No se pudo abrir la imagen.")
                val engine = PaddleOcrEngine(PaddleModelFiles(modelRoot))
                val result = try {
                    engine.recognize(
                        OcrInput(bitmap),
                        OcrOptions(
                            languageTags = listOf("ja"),
                            maxRegions = 256,
                            writingDirection = OcrWritingDirection.HORIZONTAL
                        )
                    )
                } finally {
                    engine.close()
                }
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
                runOnUiThread {
                    status.text = "Reconocimiento terminado."
                    output.text = report
                    chooseButton.isEnabled = true
                }
            } catch (t: Exception) {
                runOnUiThread {
                    status.text = "Error OCR: " + (t.message ?: t.javaClass.simpleName)
                    chooseButton.isEnabled = true
                }
            } finally {
                bitmap?.recycle()
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val PICK_IMAGE = 42
    }
}
