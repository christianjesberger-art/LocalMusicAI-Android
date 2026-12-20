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

    fun voices(): List<File> = voiceDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() } ?: emptyList()
    fun audio(): List<File> = audioDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun projects(): List<File> = projectDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun createProject(): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.GERMANY).format(Date())
        return File(projectDir, "Projekt_$stamp.project").apply {
            writeText("name=Projekt_$stamp\ncreated=${System.currentTimeMillis()}\n")
        }
    }
}
