package de.localmusicai.android

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LocalStore(private val context: Context) {
    private val root = File(context.filesDir, "local_music_ai").apply { mkdirs() }
    private val audioDir = File(root, "audio").apply { mkdirs() }
    private val voiceDir = File(root, "voices").apply { mkdirs() }
    private val projectDir = File(root, "projects").apply { mkdirs() }
    private val modelDir = File(root, "rvc_models").apply { mkdirs() }
    private val synthDir = File(modelDir, "synth").apply { mkdirs() }
    private val hubertDir = File(modelDir, "hubert").apply { mkdirs() }
    private val pitchDir = File(modelDir, "pitch").apply { mkdirs() }

    fun import(uri: Uri, voice: Boolean): File {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "import_${System.currentTimeMillis()}"
        val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val extension = safeName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val accepted = if (voice) setOf("pth", "index", "onnx", "json", "txt", "yaml", "yml")
                       else setOf("mp3", "wav", "flac", "m4a", "aac", "ogg", "opus")
        require(extension in accepted) { "Dateiformat .$extension wird nicht unterstützt." }
        val folder = if (voice) voiceDir else audioDir
        val target = File(folder, safeName).let { if (it.exists()) File(folder, "${System.currentTimeMillis()}_$safeName") else it }
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Datei konnte nicht geöffnet werden." }
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target
    }

    fun importRvcModel(uri: Uri, slot: String): File {
        require(slot in setOf("synth", "hubert", "pitch")) { "Unbekannter Modellplatz." }
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "model.onnx"
        val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._ -]"), "_")
        require(safeName.endsWith(".onnx", ignoreCase = true)) {
            "Für den Modellplatz wird eine ONNX-Datei benötigt. Applio .pth/.index-Dateien bleiben separat importierbar."
        }
        val folder = when (slot) {
            "synth" -> synthDir
            "hubert" -> hubertDir
            else -> pitchDir
        }
        val target = File(folder, safeName).let {
            if (it.exists()) File(folder, "${System.currentTimeMillis()}_$safeName") else it
        }
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Modell-Datei konnte nicht geöffnet werden." }
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target
    }

    fun rvcModels(): Map<String, List<File>> = mapOf(
        "synth" to (synthDir.listFiles()?.filter { it.isFile } ?: emptyList()),
        "hubert" to (hubertDir.listFiles()?.filter { it.isFile } ?: emptyList()),
        "pitch" to (pitchDir.listFiles()?.filter { it.isFile } ?: emptyList())
    )

    fun voices(): List<File> = voiceDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() } ?: emptyList()
    fun audio(): List<File> = audioDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun projects(): List<File> = projectDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun saveSongDraft(title: String, style: String, mood: String, lyrics: String, bpm: Int, duration: Int, voice: String): File {
        val safeTitle = title.trim().ifBlank { "Songidee" }
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(48)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val target = File(projectDir, "${stamp}_${safeTitle}.songdraft")
        val content = buildString {
            appendLine("title=$safeTitle")
            appendLine("style=${style.replace("\\n", " ").trim()}")
            appendLine("mood=${mood.replace("\\n", " ").trim()}")
            appendLine("bpm=$bpm")
            appendLine("duration_seconds=$duration")
            appendLine("voice=$voice")
            appendLine("[lyrics]")
            append(lyrics)
        }
        target.writeText(content)
        return target
    }

    fun createProject(): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.GERMANY).format(Date())
        return File(projectDir, "Projekt_$stamp.project").apply {
            writeText("name=Projekt_$stamp\ncreated=${System.currentTimeMillis()}\n")
        }
    }
}
