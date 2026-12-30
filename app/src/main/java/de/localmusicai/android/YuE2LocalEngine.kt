package de.localmusicai.android

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

internal object NativeYueEngine {
    init { System.loadLibrary("yueengine") }
    @JvmStatic external fun runEngine(args: Array<String>, logPath: String): Int
}

/** Downloads and runs the YuE2 model locally. Network is used only for the initial model files. */
object YuE2LocalEngine {
    private const val MODEL = "YuE2-3B-Q5_K_M.gguf"
    private const val VAE = "YuE2-Vae-F32.gguf"
    private const val MERT = "MERT-v2-FullSong-Q8_0.gguf"
    private const val TOKENIZER = "yue2-mothersuperior-realaudio-tokenizer-v4-Q8_0.gguf"
    private const val TRANSCRIBER = "SheetSage2-Q8_0.gguf"
    private const val MERT_URL = "https://huggingface.co/Serveurperso/YuE2-GGUF/resolve/main/$MERT"
    private const val TOKENIZER_URL = "https://huggingface.co/Serveurperso/YuE2-GGUF/resolve/main/$TOKENIZER"
    private const val TRANSCRIBER_URL = "https://huggingface.co/Serveurperso/YuE2-GGUF/resolve/main/$TRANSCRIBER"
    private const val MODEL_URL = "https://huggingface.co/Serveurperso/YuE2-GGUF/resolve/main/$MODEL"
    private const val VAE_URL = "https://huggingface.co/Serveurperso/YuE2-GGUF/resolve/main/$VAE"
    private const val MODEL_SHA = "cd3efd250b734a229172800f08f33a893ad1f66b521666e176cdae4a0729b281"
    private const val VAE_SHA = "93e49dfb1970e89ad64cacb17cf13b5d05f6bb30ef7ed3adae3050bcb728638a"
    private const val BASE = "http://127.0.0.1:8087"
    @Volatile private var starting = false
    /** Experimental Vulkan backend. Read once when the engine starts; off again after an app restart. */
    @Volatile var useGpu = false
    @Volatile var engineLaunched = false
        private set
    /** Skips the score and halves the render steps. Faster, possibly lower quality. */
    @Volatile var fastMode = false

    // Do not hash multi-gigabyte weights during every Compose recomposition.
    // SHA-256 is checked once immediately after each download.
    fun modelsReady(dir: File) =
        File(dir, MODEL).let { it.isFile && it.length() >= 2_500_000_000L } &&
        File(dir, VAE).let { it.isFile && it.length() >= 500_000_000L }

    fun remixModelsReady(dir: File): Boolean =
        File(dir, MERT).let { it.isFile && it.length() >= 850_000_000L } &&
        File(dir, TOKENIZER).let { it.isFile && it.length() >= 40_000_000L } &&
        File(dir, TRANSCRIBER).let { it.isFile && it.length() >= 90_000_000L }

    fun downloadRemixModels(dir: File, progress: (String) -> Unit) {
        dir.mkdirs()
        downloadAux(MERT_URL, File(dir, MERT), "Audio-Encoder", 850_000_000L, progress)
        downloadAux(TOKENIZER_URL, File(dir, TOKENIZER), "Remix-Tokenizer", 40_000_000L, progress)
        downloadAux(TRANSCRIBER_URL, File(dir, TRANSCRIBER), "Melodie-Erkennung", 90_000_000L, progress)
    }

    private fun downloadAux(url: String, target: File, label: String, minimumBytes: Long, progress: (String) -> Unit) {
        if (target.isFile && target.length() >= minimumBytes) return
        val part = File(target.parentFile, target.name + ".part")
        var offset = if (part.exists()) part.length() else 0L
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 30000; readTimeout = 120000; if (offset > 0) setRequestProperty("Range", "bytes=$offset-") }
        try {
            val code = c.responseCode
            if (code !in 200..299) error("$label Download HTTP $code")
            val append = code == 206 && offset > 0
            if (!append) { offset = 0; part.delete() }
            val total = c.getHeaderFieldLong("Content-Length", -1L).let { if (it > 0) it + offset else -1L }
            val started = System.currentTimeMillis()
            var last = 0L
            var count = offset
            c.inputStream.use { input -> FileOutputStream(part, append).use { output ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    count += n
                    val now = System.currentTimeMillis()
                    if (now - last >= 500 || (total > 0 && count >= total)) {
                        val elapsed = ((now - started).coerceAtLeast(1L)) / 1000.0
                        val speed = (count - offset) / elapsed
                        val percent = if (total > 0) "${count * 100 / total} %" else "${count / 1024 / 1024} MB"
                        val eta = if (total > 0 && speed > 0) " · noch ${formatEta(((total - count).coerceAtLeast(0L) / speed).toLong())}" else ""
                        progress("$label: $percent$eta")
                        last = now
                    }
                }
                output.fd.sync()
            } }
        } finally { c.disconnect() }
        require(part.length() >= minimumBytes) { "$label ist unvollständig heruntergeladen." }
        target.delete(); check(part.renameTo(target)) { "$label konnte nicht gespeichert werden." }
    }

    fun downloadModels(dir: File, progress: (String) -> Unit) {
        dir.mkdirs()
        download(MODEL_URL, File(dir, MODEL), MODEL_SHA, "Musikmodell", progress)
        download(VAE_URL, File(dir, VAE), VAE_SHA, "Audio-Decoder", progress)
    }

    private fun download(url: String, target: File, sha: String, label: String, progress: (String) -> Unit) {
        if (verify(target, sha)) return
        val part = File(target.parentFile, target.name + ".part")
        var offset = if (part.exists()) part.length() else 0L
        val startedAt = System.currentTimeMillis()
        var lastProgressAt = 0L
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000; readTimeout = 120000
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            val code = c.responseCode
            if (code !in 200..299) error("Modelserver HTTP $code")
            val append = code == 206 && offset > 0
            if (!append) { offset = 0; part.delete() }
            val total = c.getHeaderFieldLong("Content-Length", -1L).let { if (it > 0) it + offset else -1L }
            var count = offset
            c.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n); count += n
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 500 || (total > 0 && count >= total)) {
                            val elapsedSeconds = ((now - startedAt).coerceAtLeast(1L)) / 1000.0
                            val downloaded = (count - offset).coerceAtLeast(0L)
                            val speed = if (elapsedSeconds > 0) downloaded / elapsedSeconds else 0.0
                            val remaining = if (total > 0 && speed > 0) ((total - count).coerceAtLeast(0L) / speed).toLong() else -1L
                            val percent = if (total > 0) "${(count * 100 / total).toInt()} %" else "${count / 1024 / 1024} MB"
                            val eta = if (remaining >= 0) " · noch " + formatEta(remaining) else ""
                            val rate = if (speed > 0) " · " + (speed / 1024 / 1024).toInt() + " MB/s" else ""
                            progress("$label: $percent$eta$rate")
                            lastProgressAt = now
                        }
                    }
                    output.fd.sync()
                }
            }
        } finally { c.disconnect() }
        progress("$label: Prüfsumme wird geprüft …")
        require(sha256(part) == sha) { "$label ist beschädigt; bitte den Download erneut starten." }
        if (target.exists()) target.delete()
        check(part.renameTo(target)) { "Modelldatei konnte nicht gespeichert werden." }
    }

    private fun formatEta(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hours > 0 -> "${hours} h ${minutes} min"
            minutes > 0 -> "${minutes} min ${secs} s"
            else -> "${secs} s"
        }
    }

    private fun verify(file: File, expected: String) =
        file.isFile && file.length() > 1024 && runCatching { sha256(file) == expected }.getOrDefault(false)

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1024 * 1024).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; md.update(buffer, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun health() = runCatching {
        val c = (URL("$BASE/health").openConnection() as HttpURLConnection).apply { connectTimeout = 1000; readTimeout = 1000 }
        try { c.responseCode == 200 } finally { c.disconnect() }
    }.getOrDefault(false)

    private fun start(dir: File, progress: (String) -> Unit) {
        if (health()) return
        synchronized(this) {
            if (!starting && !health()) {
                starting = true
                engineLaunched = true
                val log = File(dir, "engine.log")
                Thread({
                    try {
                        NativeYueEngine.runEngine(
                            (arrayOf("yue-server", "--host", "127.0.0.1", "--port", "8087",
                                "--model", File(dir, MODEL).absolutePath, "--vae", File(dir, VAE).absolutePath,
                                "--device", if (useGpu) "Vulkan0" else "CPU", "--max-batch", "1", "--max-seq", "8192") +
                    if (remixModelsReady(dir)) arrayOf("--tokenizer", File(dir, TOKENIZER).absolutePath, "--transcriber", File(dir, TRANSCRIBER).absolutePath) else emptyArray()),
                            log.absolutePath
                        )
                    } catch (e: Throwable) {
                        log.appendText("\n" + e.toString() + "\n")
                    } finally { starting = false }
                }, "YuE2-engine").apply { isDaemon = true; start() }
            }
        }
        progress("Lokale YuE2-Engine lädt das Modell …")
        repeat(300) {
            if (health()) return
            Thread.sleep(1000)
        }
        val detail = File(dir, "engine.log").takeIf { it.exists() }?.readLines()?.takeLast(12)?.joinToString("\n").orEmpty()
        error("YuE2 konnte nicht starten. $detail")
    }

    fun generate(dir: File, audioDir: File, title: String, style: String, mood: String, lyrics: String,
        bpm: Int, duration: Int, voice: String, language: String, progress: (String) -> Unit): File {
        require(modelsReady(dir)) { "Bitte zuerst die Musikmodelle herunterladen." }
        start(dir, progress)
        val vocal = when (voice) {
            "Weiblich" -> "female lead vocals"
            "Männlich" -> "male lead vocals"
            "Duett" -> "male and female duet vocals"
            else -> "instrumental, no vocals"
        }
        val lang = if (language == "Auto") "" else "$language language"
        val prompt = listOf(title, style, mood, "$bpm BPM", vocal, lang).filter { it.isNotBlank() }.joinToString(", ")
        val fast = fastMode
        val req = JSONObject().put("style", prompt)
            .put("lyrics", if (voice == "Instrumental" && lyrics.isBlank()) "[inst]" else lyrics)
            .put("cot", if (fast) "off" else "full").put("duration", duration.coerceIn(10, 360).toDouble())
            .put("steps", if (fast) 4 else 8).put("output_format", "mp3").put("mp3_bitrate", 192)
        if (fast) req.put("cfg_scale", 1.0)
        progress("Song wird vollständig auf dem Smartphone komponiert …")
        val id = json("$BASE/synth", "POST", req.toString()).optString("id")
        require(id.isNotBlank()) { "YuE2 hat keinen Auftrag zurückgegeben." }
        val generationStartedAt = System.currentTimeMillis()
        repeat(1800) { i ->
            Thread.sleep(3000)
            val status = json("$BASE/job?id=$id", "GET", null)
            when (status.optString("status")) {
                "done" -> {
                    progress("Song wird lokal gespeichert …")
                    val audio = resultAudio("$BASE/job?id=$id&result=1")
                    audioDir.mkdirs()
                    val safe = title.replace(Regex("[^A-Za-z0-9ÄÖÜäöüß _-]"), "_").trim().take(60).ifBlank { "YuE2_Song" }
                    val out = File(audioDir, "${safe}_${System.currentTimeMillis()}.mp3")
                    out.writeBytes(audio)
                    require(out.length() > 4096) { "Die Audiodatei ist unvollständig." }
                    return out
                }
                "failed" -> error(status.optString("error").ifBlank { "Songgenerierung fehlgeschlagen." })
                "cancelled" -> error("Songgenerierung abgebrochen.")
                else -> {
                    val elapsed = ((System.currentTimeMillis() - generationStartedAt) / 1000L).coerceAtLeast(0L)
                    val logFile = File(dir, "engine.log")
                    val engineLine = runCatching { logFile.readLines().takeLast(40).lastOrNull { it.isNotBlank() } }.getOrNull()
                    val detail = engineLine?.takeLast(150)?.let { " · $it" }.orEmpty()
                    progress("Song wird berechnet · ${formatEta(elapsed)} vergangen · ${status.optString("status", "läuft")}$detail")
                }
            }
        }
        error("Songgenerierung dauerte länger als 90 Minuten.")
    }


    fun remix(dir: File, audioDir: File, source: File, title: String, style: String, lyrics: String,
        sourceStart: Double, sourceEnd: Double, duration: Int, progress: (String) -> Unit): File {
        require(modelsReady(dir)) { "Bitte zuerst die YuE2-Musikmodelle herunterladen." }
        require(remixModelsReady(dir)) { "Bitte zuerst die Remix-Modelle herunterladen und die App danach neu starten." }
        require(source.isFile && source.length() > 4096L) { "Die Quelldatei ist leer oder fehlt." }
        require(source.extension.lowercase() in setOf("mp3", "wav")) { "Für Remix werden MP3 oder WAV benötigt." }
        start(dir, progress)
        val fast = fastMode
        // Fast mode skips score recognition, which listens to the whole source file
        val score = if (fast) "" else runCatching {
            progress("Melodie und Akkorde des Originals werden erkannt …")
            val scoreId = uploadAudioJob("$BASE/transcribe", source)
            val scoreState = waitJob(scoreId, "Melodie wird erkannt", progress)
            if (scoreState.optString("status") == "done") multipartJson(getBytes("$BASE/job?id=$scoreId&result=1")).optString("abc") else ""
        }.getOrDefault("")
        progress("Originalsong wird lokal analysiert …")
        val tokenId = uploadAudioJob("$BASE/tokenize", source)
        val tokenState = waitJob(tokenId, "Audio wird analysiert", progress)
        require(tokenState.optString("status") == "done") { tokenState.optString("error").ifBlank { "Audio-Analyse fehlgeschlagen." } }
        val codes = multipartJson(getBytes("$BASE/job?id=$tokenId&result=1")).optString("codes")
        require(codes.isNotBlank()) { "Der Audio-Tokenizer hat keine Songdaten geliefert." }
        progress("Songdaten erkannt · neue Version wird komponiert …")
        val request = JSONObject().put("style", style.ifBlank { "modern pop, high quality production" })
            .put("lyrics", lyrics).put("cot", if (fast) "off" else "full").put("duration", duration.coerceIn(10, 360).toDouble())
            .put("steps", if (fast) 4 else 8).put("output_format", "mp3").put("mp3_bitrate", 192)
            .put("source_tokens", codes).put("source_start", sourceStart.coerceAtLeast(0.0)).put("source_end", sourceEnd)
        if (score.isNotBlank()) request.put("abc", score)
        if (fast) request.put("cfg_scale", 1.0)
        val synthId = json("$BASE/synth", "POST", request.toString()).optString("id")
        require(synthId.isNotBlank()) { "YuE2 hat keinen Remix-Auftrag zurückgegeben." }
        val done = waitJob(synthId, "Neue Songversion wird komponiert", progress)
        require(done.optString("status") == "done") { done.optString("error").ifBlank { "Remix fehlgeschlagen." } }
        progress("Neue Version wird gespeichert …")
        val audio = resultAudio("$BASE/job?id=$synthId&result=1")
        audioDir.mkdirs()
        val safe = title.replace(Regex("[^A-Za-z0-9ÄÖÜäöüß _-]"), "_").trim().take(48).ifBlank { "Remix" }
        val out = File(audioDir, "${safe}_Remix_${System.currentTimeMillis()}.mp3")
        out.writeBytes(audio); require(out.length() > 4096L) { "Die Remix-Datei ist unvollständig." }
        return out
    }

    private fun uploadAudioJob(endpoint: String, source: File): String {
        val boundary = "----LocalMusicAI${System.currentTimeMillis()}"
        val mime = if (source.extension.equals("wav", true)) "audio/wav" else "audio/mpeg"
        val c = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 30000; readTimeout = 300000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setChunkedStreamingMode(1024 * 1024)
        }
        try {
            c.outputStream.use { out ->
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"audio\"; filename=\"${source.name}\"\r\n".toByteArray())
                out.write("Content-Type: $mime\r\n\r\n".toByteArray())
                source.inputStream().use { it.copyTo(out) }
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("Audio-Analyse HTTP $code: $body")
            return JSONObject(body).optString("id").also { require(it.isNotBlank()) { "Audio-Analyse lieferte keine Auftrags-ID." } }
        } finally { c.disconnect() }
    }

    private fun waitJob(id: String, label: String, progress: (String) -> Unit): JSONObject {
        repeat(1800) { i ->
            Thread.sleep(3000)
            val state = json("$BASE/job?id=$id", "GET", null)
            when (state.optString("status")) {
                "done", "failed", "cancelled" -> return state
                else -> progress("$label · ${((i + 1) * 3) / 60} min")
            }
        }
        error("$label dauert länger als 90 Minuten.")
    }

    private fun getBytes(url: String): ByteArray {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 300000 }
        try {
            if (c.responseCode !in 200..299) error("Ergebnis konnte nicht geladen werden.")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun multipartJson(bytes: ByteArray): JSONObject {
        val header = indexOf(bytes, "Content-Type: application/json".toByteArray())
        require(header >= 0) { "Audio-Analyse lieferte keine JSON-Songdaten." }
        val start = indexOf(bytes, "\r\n\r\n".toByteArray(), header)
        require(start >= 0) { "Ungültige Tokenizer-Antwort." }
        val bodyStart = start + 4
        val end = indexOf(bytes, "\r\n--yue2-batch-boundary".toByteArray(), bodyStart)
        require(end > bodyStart) { "Songdaten fehlen." }
        return JSONObject(String(bytes.copyOfRange(bodyStart, end), Charsets.UTF_8))
    }


    private fun json(url: String, method: String, body: String?): JSONObject {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15000; readTimeout = 120000
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("YuE2 HTTP $code: $text")
            return JSONObject(text)
        } finally { c.disconnect() }
    }

    private fun resultAudio(url: String): ByteArray {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 300000 }
        try {
            if (c.responseCode !in 200..299) error("MP3-Ergebnis konnte nicht geladen werden.")
            val bytes = c.inputStream.use { it.readBytes() }
            val header = indexOf(bytes, "Content-Type: audio/mpeg".toByteArray())
            require(header >= 0) { "YuE2-Ergebnis enthält keine MP3-Spur." }
            val separator = indexOf(bytes, "\r\n\r\n".toByteArray(), header)
            require(separator >= 0) { "Ungültige MP3-Antwort." }
            val begin = separator + 4
            val end = indexOf(bytes, "\r\n--yue2-batch-boundary".toByteArray(), begin)
            require(end > begin) { "MP3-Daten fehlen." }
            return bytes.copyOfRange(begin, end)
        } finally { c.disconnect() }
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray, from: Int = 0): Int {
        outer@ for (i in from..data.size - pattern.size) {
            for (j in pattern.indices) if (data[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }
}
