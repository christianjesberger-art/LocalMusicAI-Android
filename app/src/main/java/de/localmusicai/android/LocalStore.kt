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

    private val secretPrefs = context.getSharedPreferences("local_music_ai_secrets", Context.MODE_PRIVATE)
    private val keyAlias = "local_music_ai_fal_key"

    fun falApiKey(): String = runCatching {
        val packed = secretPrefs.getString("fal_api_key", null) ?: return ""
        val parts = packed.split(":")
        require(parts.size == 2)
        val iv = android.util.Base64.decode(parts[0], android.util.Base64.NO_WRAP)
        val encrypted = android.util.Base64.decode(parts[1], android.util.Base64.NO_WRAP)
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val secret = ks.getKey(keyAlias, null) as javax.crypto.SecretKey
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secret, javax.crypto.spec.GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveFalApiKey(value: String) {
        if (value.isBlank()) { secretPrefs.edit().remove("fal_api_key").apply(); return }
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        var secret = ks.getKey(keyAlias, null) as? javax.crypto.SecretKey
        if (secret == null) {
            val generator = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(android.security.keystore.KeyGenParameterSpec.Builder(
                keyAlias, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
            secret = generator.generateKey()
        }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, secret)
        val encrypted = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        val packed = android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP) + ":" +
            android.util.Base64.encodeToString(encrypted, android.util.Base64.NO_WRAP)
        secretPrefs.edit().putString("fal_api_key", packed).apply()
    }

    fun generateCover(source: File?, apiKey: String, title: String, style: String, mood: String,
        lyrics: String, bpm: Int, duration: Int, voice: String, language: String,
        onProgress: (String) -> Unit): File =
        AceStepClient.generateCover(source, apiKey, title, style, mood, lyrics, bpm, duration, voice, language, audioDir, onProgress)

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



    private data class PcmWavInfo(val channels: Int, val sampleRate: Int, val frames: Long, val dataOffset: Long)

    private fun readLeInt(input: java.io.RandomAccessFile): Int {
        val a = input.read(); val b = input.read(); val c = input.read(); val d = input.read()
        require(d >= 0) { "Ungültiger WAV-Header." }
        return a or (b shl 8) or (c shl 16) or (d shl 24)
    }

    private fun readLeShort(input: java.io.RandomAccessFile): Int {
        val a = input.read(); val b = input.read()
        require(b >= 0) { "Ungültiger WAV-Header." }
        return a or (b shl 8)
    }

    private fun inspectPcmWav(file: File): PcmWavInfo {
        java.io.RandomAccessFile(file, "r").use { input ->
            require(input.length() >= 44L) { file.name + ": WAV-Datei ist zu kurz." }
            val riff = ByteArray(4); input.readFully(riff)
            require(String(riff, Charsets.US_ASCII) == "RIFF") {
                file.name + ": Der Mixdown unterstützt derzeit WAV-Dateien."
            }
            readLeInt(input)
            val wave = ByteArray(4); input.readFully(wave)
            require(String(wave, Charsets.US_ASCII) == "WAVE") { "Ungültiger WAV-Header." }
            var channels = 0
            var sampleRate = 0
            var bits = 0
            var encoding = 0
            var dataOffset = -1L
            var dataSize = 0L
            while (input.filePointer + 8L <= input.length()) {
                val id = ByteArray(4); input.readFully(id)
                val chunkId = String(id, Charsets.US_ASCII)
                val chunkSize = readLeInt(input).toLong() and 0xffffffffL
                val chunkStart = input.filePointer
                when (chunkId) {
                    "fmt " -> {
                        encoding = readLeShort(input)
                        channels = readLeShort(input)
                        sampleRate = readLeInt(input)
                        readLeInt(input); readLeShort(input)
                        bits = readLeShort(input)
                    }
                    "data" -> {
                        dataOffset = chunkStart
                        dataSize = minOf(chunkSize, input.length() - chunkStart)
                    }
                }
                val next = chunkStart + chunkSize + (chunkSize and 1L)
                if (next <= chunkStart || next > input.length()) break
                input.seek(next)
            }
            require(encoding == 1 && bits == 16 && channels in 1..2) {
                file.name + ": Benötigt wird unkomprimiertes PCM-WAV mit 16 Bit und 1 oder 2 Kanälen."
            }
            require(sampleRate in 8000..192000 && dataOffset >= 0L) {
                file.name + ": Audiodaten oder Abtastrate sind ungültig."
            }
            return PcmWavInfo(channels, sampleRate, dataSize / (channels * 2), dataOffset)
        }
    }

    fun mixdownWav(project: MixProject): File {
        val hasSolo = project.tracks.any { it.solo }
        val active = project.tracks.filter { !it.muted && (!hasSolo || it.solo) }
        require(active.isNotEmpty()) { "Keine aktiven Spuren zum Exportieren." }
        val infos = active.map { track ->
            val source = File(track.path)
            require(source.exists() && source.isFile) { "Quelldatei fehlt: " + track.name }
            track to inspectPcmWav(source)
        }
        val outputRate = 44100
        val totalFrames = infos.maxOf { (track, info) ->
            track.offsetMs.coerceAtLeast(0).toLong() * outputRate / 1000L +
                info.frames * outputRate / info.sampleRate
        }.coerceAtLeast(1L)
        require(totalFrames <= outputRate.toLong() * 600L) {
            "Der WAV-Export ist aus Speichergründen auf 10 Minuten begrenzt."
        }
        val safeName = project.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48)
        val output = File(audioDir, safeName + "_Mix_" + System.currentTimeMillis() + ".wav")
        val readers = infos.mapIndexed { index, _ -> java.io.RandomAccessFile(File(active[index].path), "r") }
        try {
            java.io.RandomAccessFile(output, "rw").use { out ->
                out.setLength(0)
                out.writeBytes("RIFF"); writeLeInt(out, 0)
                out.writeBytes("WAVEfmt "); writeLeInt(out, 16)
                writeLeShort(out, 1); writeLeShort(out, 2)
                writeLeInt(out, outputRate); writeLeInt(out, outputRate * 4)
                writeLeShort(out, 4); writeLeShort(out, 16)
                out.writeBytes("data"); writeLeInt(out, 0)
                val blockFrames = 4096
                var blockStart = 0L
                while (blockStart < totalFrames) {
                    val count = minOf(blockFrames.toLong(), totalFrames - blockStart).toInt()
                    val accum = FloatArray(count * 2)
                    infos.forEachIndexed { index, pair ->
                        val (track, info) = pair
                        val offsetFrames = track.offsetMs.coerceAtLeast(0).toLong() * outputRate / 1000L
                        val firstOut = maxOf(blockStart, offsetFrames)
                        val lastOut = minOf(blockStart + count, offsetFrames + info.frames * outputRate / info.sampleRate)
                        if (lastOut > firstOut) {
                            val firstSource = ((firstOut - offsetFrames) * info.sampleRate / outputRate).coerceAtLeast(0L)
                            val lastSource = (((lastOut - offsetFrames) * info.sampleRate + outputRate - 1) / outputRate).coerceAtMost(info.frames)
                            val sourceFrames = (lastSource - firstSource).toInt()
                            if (sourceFrames > 0) {
                                val raw = ByteArray(sourceFrames * info.channels * 2)
                                val reader = readers[index]
                                reader.seek(info.dataOffset + firstSource * info.channels * 2L)
                                reader.readFully(raw)
                                val gain = track.gain.coerceIn(0f, 2f)
                                val pan = track.pan.coerceIn(-1f, 1f)
                                val lg = gain * if (pan > 0f) 1f - pan else 1f
                                val rg = gain * if (pan < 0f) 1f + pan else 1f
                                var frame = firstOut
                                while (frame < lastOut) {
                                    val si = (((frame - offsetFrames) * info.sampleRate) / outputRate - firstSource)
                                        .toInt().coerceIn(0, sourceFrames - 1)
                                    val bi = si * info.channels * 2
                                    val left = ((raw[bi].toInt() and 255) or (raw[bi + 1].toInt() shl 8)).toShort().toInt()
                                    val right = if (info.channels == 2)
                                        ((raw[bi + 2].toInt() and 255) or (raw[bi + 3].toInt() shl 8)).toShort().toInt()
                                    else left
                                    val dest = (frame - blockStart).toInt() * 2
                                    accum[dest] += left * lg
                                    accum[dest + 1] += right * rg
                                    frame++
                                }
                            }
                        }
                    }
                    val bytes = ByteArray(count * 4)
                    for (i in accum.indices) {
                        val sample = accum[i].toInt().coerceIn(-32768, 32767)
                        bytes[i * 2] = sample.toByte()
                        bytes[i * 2 + 1] = (sample shr 8).toByte()
                    }
                    out.write(bytes)
                    blockStart += count
                }
                val dataBytes = totalFrames * 4L
                out.seek(4L); writeLeInt(out, (36L + dataBytes).toInt())
                out.seek(40L); writeLeInt(out, dataBytes.toInt())
            }
            return output
        } catch (error: Exception) {
            output.delete()
            throw error
        } finally {
            readers.forEach { runCatching { it.close() } }
        }
    }


    fun mixdownMp3(project: MixProject): File {
        val wavFile = mixdownWav(project)
        val mp3File = File(audioDir, wavFile.nameWithoutExtension + ".mp3")
        val encoder = net.qiujuer.lame.Lame(
            44100, 2, 44100, 192,
            net.qiujuer.lame.Lame.LameModel.JOINT_STEREO,
            net.qiujuer.lame.Lame.LameQuality.GOOD
        )
        try {
            java.io.RandomAccessFile(wavFile, "r").use { input ->
                require(input.length() >= 44L) { "Der WAV-Zwischenschritt ist ungültig." }
                input.seek(44L)
                var remaining = input.length() - 44L
                java.io.FileOutputStream(mp3File).use { output ->
                    val pcmBytes = ByteArray(8192 * 4)
                    while (remaining > 0L) {
                        val blockBytes = minOf(pcmBytes.size.toLong(), remaining).toInt()
                        require(blockBytes % 4 == 0) { "WAV-Audiodaten sind nicht frame-ausgerichtet." }
                        input.readFully(pcmBytes, 0, blockBytes)
                        val frames = blockBytes / 4
                        val pcm = ShortArray(frames * 2)
                        for (i in pcm.indices) {
                            val byteIndex = i * 2
                            pcm[i] = (
                                (pcmBytes[byteIndex].toInt() and 0xff) or
                                    (pcmBytes[byteIndex + 1].toInt() shl 8)
                                ).toShort()
                        }
                        val mp3Buffer = ByteArray(encoder.getMp3bufferSize(frames))
                        val encoded = encoder.encodeInterleaved(pcm, frames, mp3Buffer)
                        if (encoded > 0) output.write(mp3Buffer, 0, encoded)
                        remaining -= blockBytes
                    }
                    val flushBuffer = ByteArray(encoder.getMp3bufferSize())
                    val flushed = encoder.flush(flushBuffer)
                    if (flushed > 0) output.write(flushBuffer, 0, flushed)
                }
            }
            require(mp3File.exists() && mp3File.length() > 128L) {
                "Der MP3-Encoder hat keine gültige Audiodatei erzeugt."
            }
            return mp3File
        } catch (error: Exception) {
            mp3File.delete()
            throw error
        } finally {
            runCatching { encoder.close() }
            wavFile.delete()
        }
    }

    private fun writeLeInt(out: java.io.RandomAccessFile, value: Int) {
        out.write(value and 255); out.write((value ushr 8) and 255)
        out.write((value ushr 16) and 255); out.write((value ushr 24) and 255)
    }

    private fun writeLeShort(out: java.io.RandomAccessFile, value: Int) {
        out.write(value and 255); out.write((value ushr 8) and 255)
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
