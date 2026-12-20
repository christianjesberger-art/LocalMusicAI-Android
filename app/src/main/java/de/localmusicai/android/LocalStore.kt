package de.localmusicai.android

import android.content.Context
import android.net.Uri
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaMetadataRetriever
import android.media.MediaFormat
import android.media.MediaCodec
import android.provider.OpenableColumns
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale



data class MixTrack(
    val id: String,
    val name: String,
    val path: String,
    val offsetMs: Int = 0,
    val gain: Float = 1f,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val pan: Float = 0f
)

data class MixProject(val file: File, val name: String, val tracks: List<MixTrack>)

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

    fun trimAudioToM4a(source: File, startSeconds: Double, endSeconds: Double): File {
        require(source.exists() && source.isFile) { "Audiodatei nicht gefunden." }
        require(startSeconds >= 0.0 && endSeconds > startSeconds) { "Der Endpunkt muss hinter dem Startpunkt liegen." }
        val extractor = MediaExtractor()
        val retriever = MediaMetadataRetriever()
        val output = File(audioDir, source.nameWithoutExtension + "_schnitt_" + System.currentTimeMillis() + ".m4a")
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            retriever.setDataSource(source.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: error("Audiodauer konnte nicht ermittelt werden.")
            val startUs = (startSeconds * 1_000_000.0).toLong()
            val endUs = (endSeconds * 1_000_000.0).toLong()
            require(endUs <= durationMs * 1000L) { "Der Endpunkt liegt hinter dem Ende der Datei (" + (durationMs / 1000.0) + " Sekunden)." }
            extractor.setDataSource(source.absolutePath)
            var audioTrack = -1
            var audioFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrack = index
                    audioFormat = format
                    break
                }
            }
            require(audioTrack >= 0 && audioFormat != null) { "Keine unterstützte Audiospur gefunden." }
            extractor.selectTrack(audioTrack)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outputTrack = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val maxInput = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 8 * 1024 * 1024)
                else 1024 * 1024
            val buffer = java.nio.ByteBuffer.allocateDirect(maxInput)
            val info = MediaCodec.BufferInfo()
            var written = 0
            var firstSampleTime = -1L
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val time = extractor.sampleTime
                if (time < 0 || time >= endUs) break
                if (firstSampleTime < 0) firstSampleTime = time
                info.set(0, size, (time - firstSampleTime).coerceAtLeast(0L), extractor.sampleFlags)
                muxer.writeSampleData(outputTrack, buffer, info)
                written++
                if (!extractor.advance()) break
            }
            require(written > 0) { "Im gewählten Bereich wurden keine Audiodaten gefunden." }
            muxer.stop()
            muxerStarted = false
            return output
        } catch (error: Exception) {
            output.delete()
            throw IllegalArgumentException(
                "Audio-Schnitt fehlgeschlagen. Das Format oder der Codec wird möglicherweise nicht unterstützt. Details: " + error.message,
                error
            )
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { retriever.release() }
        }
    }


    fun mixProjects(): List<File> = projectDir.listFiles()
        ?.filter { it.isFile && it.name.endsWith(".mixproject") }
        ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun createMixProject(name: String): File {
        val safeName = name.trim().ifBlank { "Mehrspurprojekt" }
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(48)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val file = File(projectDir, "${stamp}_${safeName}.mixproject")
        file.writeText("name=${java.util.Base64.getEncoder().encodeToString(safeName.toByteArray(Charsets.UTF_8))}\n")
        return file
    }

    fun loadMixProject(file: File): MixProject {
        require(file.exists() && file.extension == "mixproject") { "Mehrspurprojekt nicht gefunden." }
        val lines = file.readLines()
        val name = lines.firstOrNull { it.startsWith("name=") }?.substringAfter("=")
            ?.let { runCatching { String(java.util.Base64.getDecoder().decode(it), Charsets.UTF_8) }.getOrNull() }
            ?: file.nameWithoutExtension
        val tracks = lines.filter { it.startsWith("track|") }.mapNotNull { line ->
            runCatching {
                val p = line.split('|')
                MixTrack(
                    id = p[1],
                    name = String(java.util.Base64.getDecoder().decode(p[2]), Charsets.UTF_8),
                    path = String(java.util.Base64.getDecoder().decode(p[3]), Charsets.UTF_8),
                    offsetMs = p[4].toInt().coerceIn(0, 300_000),
                    gain = p[5].toFloat().coerceIn(0f, 2f),
                    muted = p[6].toBoolean(),
                    solo = p.getOrNull(7)?.toBoolean() ?: false,
                    pan = p.getOrNull(8)?.toFloatOrNull()?.coerceIn(-1f, 1f) ?: 0f
                )
            }.getOrNull()
        }
        return MixProject(file, name, tracks)
    }

    fun saveMixProject(project: MixProject) {
        val encodedName = java.util.Base64.getEncoder().encodeToString(project.name.toByteArray(Charsets.UTF_8))
        val body = buildString {
            appendLine("name=$encodedName")
            project.tracks.forEach { track ->
                val trackName = java.util.Base64.getEncoder().encodeToString(track.name.toByteArray(Charsets.UTF_8))
                val path = java.util.Base64.getEncoder().encodeToString(track.path.toByteArray(Charsets.UTF_8))
                appendLine("track|${track.id}|$trackName|$path|${track.offsetMs.coerceIn(0, 300_000)}|${track.gain.coerceIn(0f, 2f)}|${track.muted}|${track.solo}|${track.pan.coerceIn(-1f, 1f)}")
            }
        }
        project.file.writeText(body)
    }

    fun addMixTrack(projectFile: File, audio: File): MixProject {
        require(audio.exists() && audio.isFile) { "Audiodatei nicht gefunden." }
        val project = loadMixProject(projectFile)
        if (project.tracks.any { it.path == audio.absolutePath }) return project
        val track = MixTrack(
            id = java.util.UUID.randomUUID().toString(),
            name = audio.name,
            path = audio.absolutePath
        )
        return project.copy(tracks = project.tracks + track).also { saveMixProject(it) }
    }

    fun updateMixTrack(project: MixProject, updatedTrack: MixTrack): MixProject {
        val updated = project.copy(tracks = project.tracks.map { if (it.id == updatedTrack.id) updatedTrack else it })
        saveMixProject(updated)
        return updated
    }

    fun removeMixTrack(project: MixProject, trackId: String): MixProject {
        val updated = project.copy(tracks = project.tracks.filterNot { it.id == trackId })
        saveMixProject(updated)
        return updated
    }

    fun createProject(): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.GERMANY).format(Date())
        return File(projectDir, "Projekt_$stamp.project").apply {
            writeText("name=Projekt_$stamp\ncreated=${System.currentTimeMillis()}\n")
        }
    }
}
