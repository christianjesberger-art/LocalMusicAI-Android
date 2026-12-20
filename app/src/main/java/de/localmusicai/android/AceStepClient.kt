package de.localmusicai.android

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Android client for fal.ai hosted ACE-Step generation and audio remix. */
object AceStepClient {
    private const val CONNECT_TIMEOUT = 30000
    private const val READ_TIMEOUT = 120000
    private const val QUEUE = "https://queue.fal.run"
    private const val STORAGE = "https://rest.alpha.fal.ai"

    fun generateCover(source: File?, apiKey: String, title: String, style: String, mood: String,
        lyrics: String, bpm: Int, duration: Int, voice: String, language: String,
        outputDir: File, onProgress: (String) -> Unit): File {
        require(apiKey.isNotBlank()) { "Bitte zuerst deinen fal.ai API-Schlüssel eintragen." }
        require(source == null || (source.exists() && source.isFile)) { "Quelldatei nicht gefunden." }
        val tags = listOf(title.trim(), style.trim(), mood.trim(), "$bpm BPM",
            when (voice) { "Weiblich" -> "female vocals"; "Männlich" -> "male vocals"; "Duett" -> "duet vocals"; else -> "instrumental" },
            when (language) { "de" -> "German"; "en" -> "English"; else -> "" })
            .filter { it.isNotBlank() }.joinToString(", ")
        val finalLyrics = if (voice == "Instrumental" && lyrics.isBlank()) "[inst]" else lyrics
        val endpoint = if (source != null) "fal-ai/ace-step/audio-to-audio" else "fal-ai/ace-step"
        val input = JSONObject()
        if (source != null) {
            onProgress("Quelldatei zum Musikdienst hochladen …")
            input.put("audio_url", uploadSource(source, apiKey))
                .put("original_tags", "original audio").put("edit_mode", "remix")
                .put("original_lyrics", "").put("tags", tags).put("lyrics", finalLyrics)
                .put("number_of_steps", 27)
        } else {
            input.put("tags", tags).put("lyrics", finalLyrics)
                .put("duration", duration.coerceIn(5, 240)).put("number_of_steps", 27)
        }
        input.put("enable_safety_checker", true)
        onProgress("Song-Erstellung in der Cloud starten …")
        val id = request("$QUEUE/$endpoint", "POST", apiKey, input.toString().toByteArray()).optString("request_id")
        require(id.isNotBlank()) { "Der Musikdienst hat keinen Auftrag bestätigt." }
        onProgress("KI erstellt deinen Song …")
        val result = waitForResult(endpoint, id, apiKey, onProgress)
        val audioUrl = (result.optJSONObject("audio") ?: result).optString("url")
        require(audioUrl.startsWith("https://")) { "Der Musikdienst hat keine gültige Audio-URL zurückgegeben." }
        onProgress("Fertigen Song aufs Smartphone herunterladen …")
        return downloadAudio(audioUrl, outputDir)
    }

    private fun uploadSource(source: File, apiKey: String): String {
        val mime = when (source.extension.lowercase()) {
            "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"; "flac" -> "audio/flac"; "ogg" -> "audio/ogg"; "opus" -> "audio/opus"
            else -> "application/octet-stream"
        }
        val init = request("$STORAGE/storage/upload/initiate?storage_type=fal-cdn-v3", "POST", apiKey,
            JSONObject().put("content_type", mime).put("file_name", source.name).toString().toByteArray())
        val uploadUrl = init.optString("upload_url")
        val fileUrl = init.optString("file_url")
        require(uploadUrl.startsWith("https://") && fileUrl.startsWith("https://")) { "Datei-Upload konnte nicht vorbereitet werden." }
        val c = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"; doOutput = true; connectTimeout = CONNECT_TIMEOUT; readTimeout = READ_TIMEOUT
            setRequestProperty("Content-Type", mime)
        }
        try {
            BufferedOutputStream(c.outputStream).use { out -> source.inputStream().use { it.copyTo(out, 65536) } }
            if (c.responseCode !in 200..299) error("Quelldatei-Upload fehlgeschlagen (HTTP ${c.responseCode}).")
        } finally { c.disconnect() }
        return fileUrl
    }

    private fun waitForResult(endpoint: String, id: String, key: String, progress: (String) -> Unit): JSONObject {
        val root = "$QUEUE/$endpoint/requests/$id"
        repeat(600) { i ->
            Thread.sleep(3000)
            val state = request("$root/status", "GET", key, null)
            when (state.optString("status").uppercase()) {
                "COMPLETED" -> return request(root, "GET", key, null)
                "FAILED" -> error(state.optString("error").ifBlank { "Die KI konnte den Song nicht erstellen." })
                else -> if (i % 4 == 0) progress("KI arbeitet … ${state.optString("status", "in Warteschlange")}")
            }
        }
        error("Zeitüberschreitung: Der Musikdienst hat nach 30 Minuten kein Ergebnis geliefert.")
    }

    private fun request(url: String, method: String, key: String, body: ByteArray?): JSONObject {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = CONNECT_TIMEOUT; readTimeout = READ_TIMEOUT
            setRequestProperty("Authorization", "Key $key"); setRequestProperty("Accept", "application/json")
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("fal.ai Fehler HTTP $code: $text")
            return JSONObject(text)
        } finally { c.disconnect() }
    }

    private fun downloadAudio(url: String, dir: File): File {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT; readTimeout = READ_TIMEOUT
        }
        val ext = URL(url).path.substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("mp3","wav","flac","opus","aac","m4a") } ?: "wav"
        val outFile = File(dir, "AI_Song_${System.currentTimeMillis()}.$ext")
        try {
            if (c.responseCode !in 200..299) error("Song-Download fehlgeschlagen (HTTP ${c.responseCode}).")
            BufferedInputStream(c.inputStream).use { input -> BufferedOutputStream(outFile.outputStream()).use { input.copyTo(it, 65536) } }
            require(outFile.length() > 1024) { "Die heruntergeladene Audiodatei ist leer oder unvollständig." }
            return outFile
        } catch (e: Exception) { outFile.delete(); throw e } finally { c.disconnect() }
    }
}
