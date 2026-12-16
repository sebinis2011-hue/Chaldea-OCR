package dev.chaldea.translation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Copies a user-selected GGUF into app-private storage. No broad storage permission,
 * root, Termux, or model auto-download is required.
 */
class GgufModelStore(context: Context) {
    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences("chaldea_models", Context.MODE_PRIVATE)

    data class Model(val name: String, val path: String, val sizeBytes: Long, val sha256: String)

    fun createOpenDocumentIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_TITLE, "Seleccionar modelo GGUF")
    }

    fun importFrom(uri: Uri): Model {
        val resolver = appContext.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: "translation-model.gguf"
        require(displayName.endsWith(".gguf", ignoreCase = true)) { "El archivo seleccionado no es GGUF." }

        val rawBaseName = displayName.substringBeforeLast('.', displayName)
        val safeBaseName = rawBaseName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_')
            .take(90)
            .ifBlank { "translation-model" }
        val safeName = "$safeBaseName.gguf"
        val target = File(modelsDir, safeName)
        val temporary = File(modelsDir, "$safeName.importing")
        val backup = File(modelsDir, "$safeName.previous")
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L

        // Recover a previous model if the process died between the two atomic renames.
        if (!target.exists() && backup.exists()) {
            check(backup.renameTo(target)) { "No se pudo recuperar la versión anterior del modelo." }
        }

        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        copied += count
                    }
                    output.fd.sync()
                }
            } ?: error("Android no pudo abrir el archivo seleccionado.")
            require(copied >= 4L) { "El archivo GGUF está vacío o incompleto." }

            val magic = ByteArray(4)
            FileInputStream(temporary).use { input ->
                check(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                    "El archivo seleccionado no tiene una cabecera GGUF válida."
                }
            }

            // Preserve the previous model until the replacement has been committed.
            if (backup.exists()) check(backup.delete()) { "No se pudo limpiar una copia de seguridad antigua." }
            if (target.exists()) check(target.renameTo(backup)) {
                "No se pudo proteger el modelo anterior antes de reemplazarlo."
            }
            if (!temporary.renameTo(target)) {
                if (backup.exists() && !backup.renameTo(target)) {
                    error("No se pudo instalar el modelo nuevo ni restaurar el anterior. La copia anterior sigue protegida en: ${backup.absolutePath}")
                }
                error("No se pudo guardar el nuevo modelo; se restauró la versión anterior.")
            }
            if (backup.exists()) backup.delete()
        } finally {
            if (temporary.exists()) temporary.delete()
        }

        val model = Model(safeName, target.absolutePath, copied, digest.digest().joinToString("") { "%02x".format(it) })
        preferences.edit().putString("selected_model_path", model.path).putString("selected_model_name", model.name).apply()
        return model
    }

    fun selectedModelPath(): String? = preferences.getString("selected_model_path", null)
        ?.takeIf { File(it).isFile }

    fun listModels(): List<Model> = modelsDir.listFiles()
        ?.filter { it.isFile && it.extension.equals("gguf", ignoreCase = true) }
        ?.map { Model(it.name, it.absolutePath, it.length(), "") }
        ?.sortedBy { it.name.lowercase() }
        ?: emptyList()
}
