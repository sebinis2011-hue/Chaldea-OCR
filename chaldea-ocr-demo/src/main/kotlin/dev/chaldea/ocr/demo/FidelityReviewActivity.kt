package dev.chaldea.ocr.demo

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import dev.chaldea.ocr.CharacterErrorRateCalculator
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Fully local review screen for comparing the source image, OCR output,
 * generated translation and independently reviewed reference texts.
 */
class FidelityReviewActivity : Activity() {
    private lateinit var sourceReference: EditText
    private lateinit var translationReference: EditText
    private lateinit var reviewerNotes: EditText
    private lateinit var errorClass: Spinner
    private lateinit var sourceLanguage: Spinner
    private lateinit var cerResult: TextView

    private var imagePath: String = ""
    private var imageSha256: String = ""
    private var sourceOcr: String = ""
    private var translationOutput: String = ""
    private var translationInput: String = ""
    private var ocrEngineId: String = ""
    private var translatorModelName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH).orEmpty()
        imageSha256 = intent.getStringExtra(EXTRA_IMAGE_SHA256).orEmpty()
        sourceOcr = intent.getStringExtra(EXTRA_OCR_TEXT).orEmpty()
        translationOutput = intent.getStringExtra(EXTRA_TRANSLATION).orEmpty()
        translationInput = intent.getStringExtra(EXTRA_TRANSLATION_INPUT).orEmpty()
        ocrEngineId = intent.getStringExtra(EXTRA_OCR_ENGINE).orEmpty()
        translatorModelName = intent.getStringExtra(EXTRA_TRANSLATOR_MODEL).orEmpty()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        content.addView(TextView(this).apply {
            text = "Revisión de fidelidad"
            textSize = 23f
        })
        content.addView(TextView(this).apply {
            text = "La imagen y la revisión permanecen en este dispositivo."
            textSize = 13f
            setPadding(0, dp(6), 0, dp(14))
        })

        val preview = ImageView(this).apply {
            contentDescription = "Captura original usada para OCR"
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            val maxHeight = dp(300)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                maxHeight,
            )
        }
        val image = decodePreview(File(imagePath))
        if (image != null) preview.setImageBitmap(image)
        else preview.contentDescription = "No se pudo cargar la captura original."
        content.addView(preview)

        content.addView(sectionTitle("Idioma del texto de origen"))
        sourceLanguage = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@FidelityReviewActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Japonés (ja)", "Inglés (en)"),
            )
            setSelection(savedInstanceState?.getInt(STATE_SOURCE_LANGUAGE) ?: 0)
        }
        content.addView(sourceLanguage)

        content.addView(sectionTitle("1. Texto reconocido por OCR"))
        content.addView(readOnlyText(sourceOcr.ifBlank { "(OCR no devolvió texto.)" }))

        content.addView(sectionTitle("2. Tu transcripción de referencia"))
        sourceReference = editField(
            hint = "Escribe aquí exactamente el texto que aparece en la imagen, respetando el orden de lectura.",
            initial = savedInstanceState?.getString(STATE_SOURCE_REFERENCE).orEmpty(),
        )
        content.addView(sourceReference)

        content.addView(sectionTitle("3. Texto OCR enviado realmente al traductor"))
        content.addView(readOnlyText(
            translationInput.ifBlank { "Todavía no se ha ejecutado una traducción." }
        ))

        content.addView(sectionTitle("4. Traducción generada por Index-Translate"))
        content.addView(readOnlyText(
            translationOutput.ifBlank { "Todavía no hay traducción. Vuelve a la pantalla principal e importa un GGUF para traducir." }
        ))

        content.addView(sectionTitle("5. Traducción española de referencia"))
        translationReference = editField(
            hint = "Escribe una traducción fiable e independiente para comparar el significado.",
            initial = savedInstanceState?.getString(STATE_TRANSLATION_REFERENCE).orEmpty(),
        )
        content.addView(translationReference)

        content.addView(sectionTitle("6. Diagnóstico de la discrepancia"))
        errorClass = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@FidelityReviewActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "REFERENCE_UNCERTAIN",
                    "OCR_ERROR",
                    "READING_ORDER_ERROR",
                    "TRANSLATION_ERROR",
                    "CONTEXT_OR_GLOSSARY_ERROR",
                ),
            )
            val selected = savedInstanceState?.getInt(STATE_ERROR_CLASS) ?: 0
            setSelection(selected.coerceIn(0, 4))
        }
        content.addView(errorClass)
        reviewerNotes = editField(
            hint = "Notas: nombres, negaciones, quién habla, omisiones, tono, contexto, etc.",
            initial = savedInstanceState?.getString(STATE_NOTES).orEmpty(),
        )
        content.addView(reviewerNotes)

        val calculateButton = Button(this).apply {
            text = "Calcular fidelidad OCR (CER)"
            setOnClickListener { calculateCer() }
        }
        content.addView(calculateButton)
        cerResult = TextView(this).apply {
            text = "CER pendiente: introduce una transcripción de referencia."
            textSize = 15f
            setPadding(0, dp(10), 0, dp(10))
            setTextIsSelectable(true)
        }
        content.addView(cerResult)
        content.addView(TextView(this).apply {
            text = "WER no se calcula en esta versión: requiere un tokenizador identificado y versionado para el idioma de origen. La fidelidad semántica de la traducción se revisa manualmente con la referencia independiente; no se inventa una nota automática."
            textSize = 13f
            setPadding(0, dp(4), 0, dp(12))
        })

        content.addView(Button(this).apply {
            text = "Exportar revisión JSON"
            setOnClickListener { createExportDocument() }
        })
        content.addView(TextView(this).apply {
            text = "La exportación incluye textos y métricas, pero no adjunta la captura. No se envía nada a Internet."
            textSize = 12f
            setPadding(0, dp(8), 0, 0)
        })

        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
    }

    private fun calculateCer() {
        val reference = sourceReference.text.toString()
        if (reference.isBlank()) {
            cerResult.text = "CER pendiente: primero introduce una transcripción japonesa de referencia."
            return
        }
        val result = CharacterErrorRateCalculator.calculate(reference, sourceOcr)
        val rate = result.rate
        cerResult.text = if (rate == null) {
            "CER no disponible: la referencia no contiene caracteres."
        } else {
            String.format(
                Locale.US,
                "CER: %.2f%%  |  distancia: %d  |  caracteres de referencia: %d  |  caracteres OCR: %d\nMenor CER significa menos errores de reconocimiento. Puede superar 100%% si hay muchas inserciones.",
                rate * 100.0,
                result.editDistance,
                result.referenceCharacterCount,
                result.hypothesisCharacterCount,
            )
        }
    }

    private fun createExportDocument() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "chaldea-fidelity-review.json")
        }
        startActivityForResult(intent, REQUEST_EXPORT)
    }

    @Deprecated("Uses Activity result callback for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            val reference = sourceReference.text.toString()
            val metric = if (reference.isBlank()) null
                else CharacterErrorRateCalculator.calculate(reference, sourceOcr)
            val report = JSONObject()
                .put("schema_version", 1)
                .put("created_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
                .put("image_sha256", imageSha256)
                .put("source_language", if (sourceLanguage.selectedItemPosition == 1) "en" else "ja")
                .put("target_language", "es-419")
                .put("source_reference", reference)
                .put("ocr_output", sourceOcr)
                .put("translation_input", translationInput)
                .put("translation_reference_es", translationReference.text.toString())
                .put("translation_output_es", translationOutput)
                .put("engine", JSONObject()
                    .put("ocr", ocrEngineId.ifBlank { "unknown" })
                    .put("translator_model", if (translatorModelName.isBlank()) JSONObject.NULL else translatorModelName))
                .put("metrics", JSONObject()
                    .put("ocr_cer", metric?.rate ?: JSONObject.NULL)
                    .put("ocr_cer_percent", metric?.percentage ?: JSONObject.NULL)
                    .put("ocr_edit_distance", metric?.editDistance ?: JSONObject.NULL)
                    .put("ocr_reference_code_points", metric?.referenceCharacterCount ?: JSONObject.NULL)
                    .put("ocr_output_code_points", metric?.hypothesisCharacterCount ?: JSONObject.NULL)
                    .put("ocr_wer", JSONObject.NULL)
                    .put("translation_semantic_score", JSONObject.NULL))
                .put("review", JSONObject()
                    .put("error_class", errorClass.selectedItem?.toString() ?: "REFERENCE_UNCERTAIN")
                    .put("reviewer_notes", reviewerNotes.text.toString())
                    .put("semantic_review", "manual_pending"))
            contentResolver.openOutputStream(uri, "w")?.use { stream ->
                stream.write(report.toString(2).toByteArray(StandardCharsets.UTF_8))
                stream.flush()
            } ?: error("Android no pudo crear el archivo de exportación.")
            cerResult.text = "Revisión exportada correctamente. La imagen original no se incluyó."
        } catch (error: Exception) {
            cerResult.text = "No se pudo exportar: " + (error.message ?: error.javaClass.simpleName)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SOURCE_REFERENCE, sourceReference.text.toString())
        outState.putString(STATE_TRANSLATION_REFERENCE, translationReference.text.toString())
        outState.putString(STATE_NOTES, reviewerNotes.text.toString())
        outState.putInt(STATE_ERROR_CLASS, errorClass.selectedItemPosition)
        outState.putInt(STATE_SOURCE_LANGUAGE, sourceLanguage.selectedItemPosition)
        super.onSaveInstanceState(outState)
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 17f
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun readOnlyText(value: String) = TextView(this).apply {
        text = value
        textSize = 15f
        setTextIsSelectable(true)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setBackgroundColor(0x11000000)
    }

    private fun editField(hint: String, initial: String) = EditText(this).apply {
        this.hint = hint
        setText(initial)
        textSize = 15f
        minLines = 3
        maxLines = 8
        isSingleLine = false
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        setPadding(dp(10), dp(10), dp(10), dp(10))
    }

    private fun decodePreview(file: File): android.graphics.Bitmap? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 1200) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            },
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_IMAGE_PATH = "fidelity.image_path"
        const val EXTRA_IMAGE_SHA256 = "fidelity.image_sha256"
        const val EXTRA_OCR_TEXT = "fidelity.ocr_text"
        const val EXTRA_TRANSLATION = "fidelity.translation"
        const val EXTRA_TRANSLATION_INPUT = "fidelity.translation_input"
        const val EXTRA_OCR_ENGINE = "fidelity.ocr_engine"
        const val EXTRA_TRANSLATOR_MODEL = "fidelity.translator_model"
        private const val REQUEST_EXPORT = 51
        private const val STATE_SOURCE_REFERENCE = "fidelity.source_reference"
        private const val STATE_TRANSLATION_REFERENCE = "fidelity.translation_reference"
        private const val STATE_NOTES = "fidelity.notes"
        private const val STATE_ERROR_CLASS = "fidelity.error_class"
        private const val STATE_SOURCE_LANGUAGE = "fidelity.source_language"
    }
}
