package de.localmusicai.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * ACE-Step 1.5 native API client.
 * The heavy generation engine runs on a separate machine/server; this Android app
 * uploads the selected source audio and downloads the finished remix.
 */
object AceStepClient {
    private const val CONNECT_TIMEOUT = 20_000
    private const val READ_TIMEOUT = 120_000

    fun generateCover(
        source: File,
        endpoint: String,
        style: String,
        mood: String,
        lyrics: String,
        bpm: Int,
        duration: Int,
        voice: String,
        language: String,
        outputDir: File,
        onProgress: (String) -> Unit
    ): File {
        require(source.exists() && source.isFile) { "Quelldatei nicht gefunden." }
        val base = endpoint.trim().trimEnd('/')
        require(base.startsWith("http://") || base.startsWith("https://")) {
            "Bitte eine gültige ACE-Step-Server-URL eintragen."
        }
        onProgress("Song wird zum KI-Server hochgeladen …")
        val taskId = submitCover(base, source, style, mood, lyrics, bpm, duration, voice, language)
        onProgress("KI-Auftrag gestartet. Warte auf die neue Version …")
        val audioPath = waitForResult(base, taskId, onProgress)
        onProgress("Fertigen Song herunterladen …")
        return downloadAudio(base, audioPath, outputDir)
    }

    private fun submitCover(
        base: String, source: File, style: String, mood: String, lyrics: String,
        bpm: Int, duration: Int, voice: String, language: String
    ): String {
        val boundary = "----LocalMusicAI${UUID.randomUUID().toString().replace("-", "")}"
        val connection = (URL("$base/release_task").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        try {
            BufferedOutputStream(connection.outputStream).use { out ->
                fun field(name: String, value: String) {
                    out.write("--$boundary\r\n".toByteArray())
                    out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.write("\r\n".toByteArray())
                }
                field("prompt", listOf(style, mood, "new arrangement", if (voice == "Instrumental") "instrumental" else "$voice vocals").filter { it.isNotBlank() }.joinToString(", "))
                field("lyrics", if (voice == "Instrumental" && lyrics.isBlank()) "[Instrumental]" else lyrics)
                field("task_type", "cover")
                field("audio_cover_strength", "0.72")
                field("bpm", bpm.toString())
                field("audio_duration", duration.toString())
                field("vocal_language", if (language == "auto") "unknown" else language)
                field("audio_format", "mp3")
                field("thinking", "false")
                field("inference_steps", "8")
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"src_audio\"; filename=\"source.${source.extension.ifBlank { "audio" }}\"\r\n".toByteArray())
                out.write("Content-Type: application/octet-stream\r\n\r\n".toByteArray())
                source.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                out.write("\r\n--$boundary--\r\n".toByteArray())
                out.flush()
            }
            val body = responseText(connection)
            val root = JSONObject(body)
            val data = root.optJSONObject("data") ?: root
            val taskId = data.optString("task_id").ifBlank { data.optString("job_id") }
            if (connection.responseCode !in 200..299 || taskId.isBlank()) {
                throw IllegalStateException(root.optString("error").ifBlank { "KI-Server hat keinen Auftrag bestätigt: $body" })
            }
            return taskId
        } finally {
            connection.disconnect()
        }
    }

    private fun waitForResult(base: String, taskId: String, onProgress: (String) -> Unit): String {
        repeat(600) { attempt ->
            Thread.sleep(3000)
            val connection = (URL("$base/query_result").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            val body = try {
                connection.outputStream.use { it.write(JSONObject().put("task_id_list", JSONArray().put(taskId)).toString().toByteArray(Charsets.UTF_8)) }
                responseText(connection)
            } finally {
                connection.disconnect()
            }
            val root = JSONObject(body)
            val data = root.optJSONArray("data")
            val task = data?.optJSONObject(0) ?: root.optJSONObject("data") ?: root
            val status = task.optInt("status", -1)
            if (status == 1) {
                var resultValue = task.opt("result")
                if (resultValue is String) resultValue = JSONArray(resultValue)
                val result = when (resultValue) {
                    is JSONArray -> resultValue.optJSONObject(0)
                    is JSONObject -> resultValue
                    else -> null
                } ?: task
                val path = result.optString("file")
                    .ifBlank { result.optJSONArray("audio_paths")?.optString(0).orEmpty() }
                    .ifBlank { result.optString("first_audio_path") }
                require(path.isNotBlank()) { "KI meldet Erfolg, aber keine Audiodatei wurde zurückgegeben." }
                return path
            }
            if (status == 2) {
                throw IllegalStateException(task.optString("error").ifBlank { "ACE-Step konnte den Song nicht erstellen." })
            }
            if (attempt % 4 == 0) onProgress("KI erstellt den Song … Status: ${if (status == 0) "Warteschlange / Berechnung" else "wird verarbeitet"}")
        }
        throw IllegalStateException("Zeitüberschreitung: Der KI-Server hat nach 30 Minuten kein Ergebnis geliefert.")
    }

    private fun downloadAudio(base: String, path: String, outputDir: File): File {
        val url = if (path.startsWith("http://") || path.startsWith("https://")) path
                  else base + "/" + path.trimStart('/')
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("Accept", "audio/*,application/octet-stream")
        }
        val extension = URL(url).path.substringAfterLast('.', "").lowercase().takeIf { it in setOf("mp3", "wav", "flac", "opus", "aac", "m4a") } ?: "mp3"
        val output = File(outputDir, "ACE_Remix_${System.currentTimeMillis()}.$extension")
        try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("Song-Download fehlgeschlagen (HTTP ${connection.responseCode}).")
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(output.outputStream()).use { out -> input.copyTo(out, 64 * 1024) }
            }
            require(output.length() > 1024L) { "Die heruntergeladene Audiodatei ist leer oder unvollständig." }
            return output
        } catch (error: Exception) {
            output.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun responseText(connection: HttpURLConnection): String {
        val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (connection.responseCode !in 200..299) {
            throw IllegalStateException("ACE-Step Serverfehler HTTP ${connection.responseCode}: $body")
        }
        return body
    }
}
