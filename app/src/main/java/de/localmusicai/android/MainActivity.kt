package de.localmusicai.android

import android.net.Uri
import android.media.MediaPlayer
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF101113)
private val CardBg = Color(0xFF1B1D21)
private val Orange = Color(0xFFFF7A1A)
private val Muted = Color(0xFF9A9DA3)

class MainActivity : ComponentActivity() {
    private lateinit var store: LocalStore
    private var refresh by mutableIntStateOf(0)
    private var status by mutableStateOf("Bereit – Dateien bleiben lokal")
    private var mediaPlayer: MediaPlayer? = null
    private var isPlaying by mutableStateOf(false)
    private var hasAudioLoaded by mutableStateOf(false)
    private var currentPosition by mutableIntStateOf(0)
    private var audioDuration by mutableIntStateOf(0)
    private var currentTrack by mutableStateOf("")
    private val mixPlayers = mutableListOf<MediaPlayer>()
    private var mixStartJob: Job? = null
    private var isMixPlaying by mutableStateOf(false)
    private var isGenerating by mutableStateOf(false)
    private var isDownloadingModels by mutableStateOf(false)
    private var isRemixing by mutableStateOf(false)
    private var isDownloadingRemixModels by mutableStateOf(false)

    private fun playAudio(file: File) {
        runCatching {
            mediaPlayer?.release()
            val player = MediaPlayer()
            mediaPlayer = player
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { prepared ->
                prepared.start()
                isPlaying = true
                hasAudioLoaded = true
                audioDuration = prepared.duration.coerceAtLeast(0)
                currentPosition = 0
                currentTrack = file.name
                lifecycleScope.launch {
                    while (mediaPlayer === prepared && hasAudioLoaded) {
                        if (isPlaying) {
                            currentPosition = runCatching { prepared.currentPosition }.getOrDefault(currentPosition)
                        }
                        delay(300)
                    }
                }
                status = "Wiedergabe: ${file.name}"
                refresh++
            }
            player.setOnCompletionListener { completed ->
                isPlaying = false
                hasAudioLoaded = false
                currentPosition = 0
                status = "Wiedergabe beendet: ${file.name}"
                refresh++
                completed.release()
                if (mediaPlayer === completed) mediaPlayer = null
            }
            player.setOnErrorListener { failed, _, _ ->
                isPlaying = false
                hasAudioLoaded = false
                status = "Audio konnte nicht wiedergegeben werden."
                failed.release()
                if (mediaPlayer === failed) mediaPlayer = null
                true
            }
            player.prepareAsync()
            status = "Lade Audio: ${file.name}"
        }.onFailure {
            status = "Wiedergabefehler: ${it.message}"
            isPlaying = false
            hasAudioLoaded = false
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }


    private fun playMixProject(project: MixProject) {
        stopMixPlayback()
        val hasSolo = project.tracks.any { it.solo }
        val tracks = project.tracks.filter { (!it.muted && (!hasSolo || it.solo)) && File(it.path).exists() }
        if (tracks.isEmpty()) {
            status = "Keine abspielbaren, nicht stummgeschalteten Spuren im Projekt."
            return
        }
        runCatching {
            val prepared = mutableListOf<Pair<MixTrack, MediaPlayer>>()
            var readyCount = 0
            var schedulingStarted = false
            tracks.forEach { track ->
                val player = MediaPlayer()
                mixPlayers.add(player)
                val gain = track.gain.coerceIn(0f, 1f)
                val pan = track.pan.coerceIn(-1f, 1f)
                val left = gain * if (pan > 0f) 1f - pan else 1f
                val right = gain * if (pan < 0f) 1f + pan else 1f
                player.setVolume(left, right)
                player.setDataSource(track.path)
                player.setOnPreparedListener {
                    readyCount++
                    if (readyCount == tracks.size && !schedulingStarted) {
                        schedulingStarted = true
                        isMixPlaying = true
                        status = "Mehrspur-Wiedergabe: " + tracks.size + " Spuren"
                        val origin = SystemClock.elapsedRealtime()
                        mixStartJob = lifecycleScope.launch {
                            prepared.sortedBy { it.first.offsetMs }.forEach { (item, readyPlayer) ->
                                val wait = origin + item.offsetMs - SystemClock.elapsedRealtime()
                                if (wait > 0) delay(wait)
                                if (mixPlayers.contains(readyPlayer)) {
                                    runCatching { readyPlayer.start() }.onFailure {
                                        status = "Eine Spur konnte nicht gestartet werden: " + it.message
                                    }
                                }
                            }
                        }
                    }
                }
                player.setOnErrorListener { failed, _, _ ->
                    status = "Fehler in Spur " + track.name
                    failed.release()
                    mixPlayers.remove(failed)
                    true
                }
                prepared.add(track to player)
                player.prepareAsync()
            }
        }.onFailure {
            stopMixPlayback()
            status = "Mehrspur-Wiedergabe fehlgeschlagen: " + it.message
        }
    }

    private fun stopMixPlayback() {
        mixStartJob?.cancel()
        mixStartJob = null
        mixPlayers.toList().forEach { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        mixPlayers.clear()
        isMixPlaying = false
    }

    private fun togglePlayback() {
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) {
                player.pause()
                isPlaying = false
                status = "Wiedergabe pausiert"
            } else {
                player.start()
                isPlaying = true
                status = "Wiedergabe läuft"
            }
            refresh++
        }.onFailure { status = "Player nicht verfügbar: ${it.message}" }
    }

    private fun seekPlayback(position: Int) {
        runCatching {
            val player = mediaPlayer ?: return
            player.seekTo(position.coerceIn(0, audioDuration))
            currentPosition = position.coerceIn(0, audioDuration)
        }.onFailure { status = "Springen fehlgeschlagen: ${it.message}" }
    }

    private fun stopPlayback() {
        runCatching { mediaPlayer?.stop() }
        mediaPlayer?.release()
        mediaPlayer = null
        isPlaying = false
        hasAudioLoaded = false
        currentPosition = 0
        audioDuration = 0
        status = "Wiedergabe gestoppt"
        refresh++
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        mediaPlayer = null
        stopMixPlayback()
        super.onDestroy()
    }

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importFile(it, false) }
    }
    private val voicePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importFile(it, true) }
    }
    private var pendingModelSlot = "synth"
    private val rvcModelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { selected ->
            lifecycleScope.launch {
                val result = runCatching { withContext(Dispatchers.IO) { store.importRvcModel(selected, pendingModelSlot) } }
                status = result.fold(
                    { "RVC-Modell importiert: ${it.name}" },
                    { "Modellimport fehlgeschlagen: ${it.message}" }
                )
                refresh++
            }
        }
    }

    private fun pickRvcModel(slot: String) {
        pendingModelSlot = slot
        rvcModelPicker.launch(arrayOf("*/*"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LocalStore(this)
        setContent { MusicApp() }
    }

    private fun importFile(uri: Uri, voice: Boolean) {
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { store.import(uri, voice) } }
            status = result.fold(
                { if (voice) "Stimmdatei importiert: ${it.name}" else "Audio importiert: ${it.name}" },
                { "Import fehlgeschlagen: ${it.message}" }
            )
            refresh++
        }
    }

    @Composable
    private fun MusicApp() {
        var tab by remember { mutableStateOf("Studio") }
        var activeMixProject by remember { mutableStateOf<MixProject?>(null) }
        MaterialTheme(colorScheme = darkColorScheme(primary = Orange, background = Bg, surface = CardBg)) {
            Scaffold(
                containerColor = Bg,
                bottomBar = {
                    NavigationBar(containerColor = CardBg) {
                        listOf("Studio", "Remix", "Mehrspur", "Stimmen", "Projekte").forEach { label ->
                            val icon = when (label) {
                                "Studio" -> Icons.Default.AutoAwesome
                                "Remix" -> Icons.Default.GraphicEq
                                "Mehrspur" -> Icons.Default.Timeline
                                "Stimmen" -> Icons.Default.RecordVoiceOver
                                else -> Icons.Default.FolderOpen
                            }
                            NavigationBarItem(
                                selected = tab == label, onClick = { tab = label; refresh++ },
                                icon = { Icon(icon, null) }, label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = Orange, selectedTextColor = Orange, indicatorColor = Orange.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                            )
                        }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).background(Orange, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.GraphicEq, null, tint = Color.Black)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("LOCAL MUSIC", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text("AI Studio", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    when (tab) {
                        "Studio" -> StudioScreen(
                            modelsReady = store.yueModelsReady(),
                            isGenerating = isGenerating,
                            isDownloading = isDownloadingModels,
                            status = status,
                            onDownloadModels = {
                                lifecycleScope.launch {
                                    isDownloadingModels = true
                                    status = "YuE2-Modelle werden vorbereitet …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) {
                                            store.downloadYueModels { message ->
                                                lifecycleScope.launch(Dispatchers.Main) { status = message }
                                            }
                                        }
                                    }
                                    status = result.fold({ "YuE2 ist bereit. Songgenerierung läuft lokal." }, { "Modelldownload fehlgeschlagen: ${it.message}" })
                                    isDownloadingModels = false
                                    refresh++
                                }
                            },
                            onGenerateSong = { title, style, mood, lyrics, bpm, duration, voice, language ->
                                lifecycleScope.launch {
                                    isGenerating = true
                                    status = "Lokale YuE2-Engine startet …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) {
                                            store.generateYueSong(title, style, mood, lyrics, bpm, duration, voice, language) { message ->
                                                lifecycleScope.launch(Dispatchers.Main) { status = message }
                                            }
                                        }
                                    }
                                    status = result.fold({ "Song lokal erstellt: ${it.name}" }, { "Songgenerierung fehlgeschlagen: ${it.message}" })
                                    isGenerating = false
                                    refresh++
                                }
                            },
                            onSaveDraft = { title, style, mood, lyrics, bpm, duration, voice ->
                                lifecycleScope.launch(Dispatchers.IO) {
                                    val saved = store.saveSongDraft(title, style, mood, lyrics, bpm, duration, voice)
                                    withContext(Dispatchers.Main) {
                                        status = "Songidee gespeichert: ${saved.name}"
                                        refresh++
                                    }
                                }
                            }
                        )
                        "Remix" -> RemixScreen(
                            files = store.audio(),
                            onImport = { audioPicker.launch(arrayOf("audio/*")) },
                            onPlay = { playAudio(it) },
                            onTogglePlayback = { togglePlayback() },
                            onStopPlayback = { stopPlayback() },
                            isPlaying = isPlaying,
                            hasAudioLoaded = hasAudioLoaded,
                            currentPosition = currentPosition,
                            audioDuration = audioDuration,
                            currentTrack = currentTrack,
                            onSeek = { seekPlayback(it) },
                            onTrim = { file, start, end ->
                                lifecycleScope.launch {
                                    status = "Audio wird geschnitten …"
                                    val result = runCatching { withContext(Dispatchers.IO) { store.trimAudioToM4a(file, start, end) } }
                                    status = result.fold({ "Schnitt exportiert: ${it.name}" }, { "Schnitt fehlgeschlagen: ${it.message}" })
                                    refresh++
                                }
                            },
                            remixModelsReady = store.yueRemixModelsReady(),
                            isRemixing = isRemixing,
                            isDownloadingModels = isDownloadingRemixModels,
                            status = status,
                            onDownloadModels = {
                                lifecycleScope.launch {
                                    isDownloadingRemixModels = true
                                    status = "Remix-Modelle werden heruntergeladen (zusätzlich ca. 1,1 GB) …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) {
                                            store.downloadYueRemixModels { message ->
                                                lifecycleScope.launch(Dispatchers.Main) { status = message }
                                            }
                                        }
                                    }
                                    status = result.fold(
                                        { "Remix-Modelle bereit. Bitte die App einmal vollständig schließen und neu öffnen." },
                                        { "Remix-Modell-Download fehlgeschlagen: ${it.message}" }
                                    )
                                    isDownloadingRemixModels = false
                                    refresh++
                                }
                            },
                            onRemix = { file, style, lyrics, sourceStart, sourceEnd, duration ->
                                lifecycleScope.launch {
                                    isRemixing = true
                                    status = "Remix-Engine startet …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) {
                                            store.generateYueRemix(file, file.nameWithoutExtension, style, lyrics, sourceStart, sourceEnd, duration) { message ->
                                                lifecycleScope.launch(Dispatchers.Main) { status = message }
                                            }
                                        }
                                    }
                                    status = result.fold({ "Neue Songversion erstellt: ${it.name}" }, { "Remix fehlgeschlagen: ${it.message}" })
                                    isRemixing = false
                                    refresh++
                                }
                            },
                            refresh = refresh
                        )

                        "Mehrspur" -> MultitrackScreen(
                            projects = store.mixProjects(),
                            audioFiles = store.audio(),
                            activeProject = activeMixProject,
                            onCreateProject = {
                                val file = store.createMixProject("Neues Musikprojekt")
                                activeMixProject = store.loadMixProject(file)
                                status = "Mehrspurprojekt angelegt"
                                refresh++
                            },
                            onOpenProject = { file ->
                                runCatching { store.loadMixProject(file) }.onSuccess {
                                    activeMixProject = it
                                    status = "Projekt geöffnet: " + it.name
                                }.onFailure { status = "Projekt konnte nicht geöffnet werden: " + it.message }
                                refresh++
                            },
                            onAddTrack = { audio ->
                                activeMixProject?.let { project ->
                                    runCatching { store.addMixTrack(project.file, audio) }.onSuccess {
                                        activeMixProject = it
                                        status = "Spur hinzugefügt: " + audio.name
                                    }.onFailure { status = "Spur konnte nicht hinzugefügt werden: " + it.message }
                                    refresh++
                                }
                            },
                            onUpdateTrack = { track ->
                                activeMixProject?.let { project -> activeMixProject = store.updateMixTrack(project, track) }
                                refresh++
                            },
                            onRemoveTrack = { trackId ->
                                activeMixProject?.let { project -> activeMixProject = store.removeMixTrack(project, trackId) }
                                refresh++
                            },
                            onPlayTrack = { playAudio(it) },
                            onPlayProject = { playMixProject(it) },
                            onMixdown = { project ->
                                lifecycleScope.launch {
                                    status = "WAV-Mixdown wird gerendert …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) { store.mixdownWav(project) }
                                    }
                                    status = result.fold(
                                        { "WAV-Mixdown exportiert: " + it.name },
                                        { "Mixdown fehlgeschlagen: " + it.message }
                                    )
                                    refresh++
                                }
                            },
                            onMp3Mixdown = { project ->
                                lifecycleScope.launch {
                                    status = "MP3-Mixdown wird gerendert …"
                                    val result = runCatching {
                                        withContext(Dispatchers.IO) { store.mixdownMp3(project) }
                                    }
                                    status = result.fold(
                                        { "MP3-Mixdown exportiert: " + it.name },
                                        { "MP3-Export fehlgeschlagen: " + it.message }
                                    )
                                    refresh++
                                }
                            },
                            onStopProject = { stopMixPlayback() },
                            isMixPlaying = isMixPlaying,
                            refresh = refresh
                        )
                        "Stimmen" -> VoicesScreen(
                            files = store.voices(),
                            models = store.rvcModels(),
                            onImport = { voicePicker.launch(arrayOf("*/*")) },
                            onImportModel = { slot -> pickRvcModel(slot) },
                            refresh = refresh
                        )
                        else -> ProjectsScreen(store.projects(), onCreate = { lifecycleScope.launch(Dispatchers.IO) { store.createProject(); withContext(Dispatchers.Main) { refresh++ } } }, refresh)
                    }
                    Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun StudioScreen(
    modelsReady: Boolean,
    isGenerating: Boolean,
    isDownloading: Boolean,
    status: String,
    onDownloadModels: () -> Unit,
    onGenerateSong: (String, String, String, String, Int, Int, String, String) -> Unit,
    onSaveDraft: (String, String, String, String, Int, Int, String) -> Unit
) {
    var title by remember { mutableStateOf("Meine Songidee") }
    var style by remember { mutableStateOf("Pop, EDM, Cinematic") }
    var mood by remember { mutableStateOf("Energetisch, emotional") }
    var lyrics by remember { mutableStateOf("") }
    var bpm by remember { mutableStateOf("120") }
    var duration by remember { mutableStateOf("120") }
    var voice by remember { mutableStateOf("Weiblich") }
    var language by remember { mutableStateOf("Deutsch") }
    var voiceMenu by remember { mutableStateOf(false) }
    var fastMode by remember { mutableStateOf(YuE2LocalEngine.fastMode) }
    var useGpu by remember { mutableStateOf(YuE2LocalEngine.useGpu) }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(isGenerating) {
        view.keepScreenOn = isGenerating
        onDispose { view.keepScreenOn = false }
    }
    var languageMenu by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Deine Musik. Deine Regeln.", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Komplette Songs direkt auf deinem Smartphone erzeugen – ohne PC, Cloud oder laufende Kosten.", color = Muted)
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Songtitel") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(value = style, onValueChange = { style = it }, label = { Text("Style / Genre / Instrumente") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(value = mood, onValueChange = { mood = it }, label = { Text("Stimmung / Beschreibung") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value = bpm, onValueChange = { bpm = it.filter(Char::isDigit).take(3) }, label = { Text("BPM") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = duration, onValueChange = { duration = it.filter(Char::isDigit).take(3) }, label = { Text("Länge (Sek.)") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { voiceMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(voice, color = Color.White, maxLines = 1)
                    Icon(Icons.Default.ArrowDropDown, null, tint = Orange)
                }
                DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }) {
                    listOf("Weiblich", "Männlich", "Duett", "Instrumental").forEach { option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = { voice = option; voiceMenu = false })
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { languageMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(language, color = Color.White, maxLines = 1)
                    Icon(Icons.Default.ArrowDropDown, null, tint = Orange)
                }
                DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                    listOf("Deutsch", "English", "Auto").forEach { option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = { language = option; languageMenu = false })
                    }
                }
            }
        }
        OutlinedTextField(value = lyrics, onValueChange = { lyrics = it }, label = { Text("Lyrics / Songtext") }, modifier = Modifier.fillMaxWidth(), minLines = 6)
        Divider(color = Color.White.copy(alpha = .10f))
        Text("LOKALE KI · YuE2 3B", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Das Modell läuft direkt auf dem Handy. Einmalig etwa 3,2 GB über WLAN herunterladen; danach ist die Songgenerierung offline und kostenlos. Für den ersten Start sollten mehrere GB Arbeitsspeicher frei sein.", color = Muted, fontSize = 12.sp)
        if (!modelsReady) {
            Button(
                onClick = onDownloadModels,
                enabled = !isDownloading && !isGenerating,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Orange)
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Modelle werden geladen …", color = Color.Black)
                } else {
                    Icon(Icons.Default.Download, null, tint = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("Kostenlose Musik-KI herunterladen", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Text("Modelle installiert · Songerstellung offline verfügbar", color = Color(0xFF8DD9A5), fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Schnellmodus", color = Color.White)
                    Text("Deutlich kürzere Rechenzeit, Klang und Songaufbau evtl. schwächer", color = Muted, fontSize = 11.sp)
                }
                Switch(checked = fastMode, enabled = !isGenerating, onCheckedChange = { fastMode = it; YuE2LocalEngine.fastMode = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Grafikchip (Vulkan, Experiment)", color = Color.White)
                    Text("Nur vor dem ersten Song änderbar. Zum Zurückstellen App ganz schließen.", color = Muted, fontSize = 11.sp)
                }
                Switch(checked = useGpu, enabled = !isGenerating && !YuE2LocalEngine.engineLaunched,
                    onCheckedChange = { useGpu = it; YuE2LocalEngine.useGpu = it })
            }
            Button(
                onClick = {
                    onGenerateSong(
                        title, style, mood, lyrics,
                        bpm.toIntOrNull()?.coerceIn(40, 240) ?: 120,
                        duration.toIntOrNull()?.coerceIn(10, 360) ?: 120,
                        voice,
                        when (language) { "Deutsch" -> "German"; "English" -> "English"; else -> "Auto" }
                    )
                },
                enabled = !isGenerating && !isDownloading && (lyrics.isNotBlank() || style.isNotBlank()),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Orange, disabledContainerColor = Orange.copy(alpha = .35f))
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Song wird lokal erstellt …", color = Color.Black)
                } else {
                    Icon(Icons.Default.AutoAwesome, null, tint = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("Song auf diesem Handy erstellen", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (isDownloading || isGenerating || status.contains("fehlgeschlagen", ignoreCase = true) || status.contains("Song lokal erstellt", ignoreCase = true)) {
            Column(
                Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (isDownloading) Icons.Default.Download else if (isGenerating) Icons.Default.GraphicEq else Icons.Default.Info,
                        null,
                        tint = Orange
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isDownloading) "MODELLDOWNLOAD" else if (isGenerating) "LOKALE SONGGENERIERUNG" else "LETZTER VORGANG",
                        color = Orange,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                val percent = Regex("(\\d{1,3}) %").find(status)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)
                if (isDownloading && percent != null) {
                    LinearProgressIndicator(
                        progress = percent / 100f,
                        modifier = Modifier.fillMaxWidth(),
                        color = Orange,
                        trackColor = Color.White.copy(alpha = .10f)
                    )
                    Text("$percent %", color = Color.White, fontWeight = FontWeight.Bold)
                } else if (isDownloading || isGenerating) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Orange,
                        trackColor = Color.White.copy(alpha = .10f)
                    )
                }
                Text(status, color = Color.White, fontSize = 12.sp)
                if (isGenerating) {
                    Text("Die Berechnung läuft direkt auf dem Handy. Je nach Länge kann das mehrere Minuten dauern.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        OutlinedButton(
            onClick = { onSaveDraft(title, style, mood, lyrics, bpm.toIntOrNull()?.coerceIn(40, 240) ?: 120, duration.toIntOrNull()?.coerceIn(10, 360) ?: 120, voice) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Save, null, tint = Orange)
            Spacer(Modifier.width(8.dp))
            Text("Songidee als Entwurf speichern")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun RemixScreen(
    files: List<File>, onImport: () -> Unit, onPlay: (File) -> Unit, onTogglePlayback: () -> Unit,
    onStopPlayback: () -> Unit, isPlaying: Boolean, hasAudioLoaded: Boolean, currentPosition: Int,
    audioDuration: Int, currentTrack: String, onSeek: (Int) -> Unit,
    onTrim: (File, Double, Double) -> Unit, remixModelsReady: Boolean, isRemixing: Boolean,
    isDownloadingModels: Boolean, status: String, onDownloadModels: () -> Unit,
    onRemix: (File, String, String, Double, Double, Int) -> Unit, refresh: Int
) {
    var selectedForRemix by remember { mutableStateOf<File?>(null) }
    var remixStyle by remember { mutableStateOf("Pop, modern, emotional, powerful drums") }
    var remixLyrics by remember { mutableStateOf("") }
    var startText by remember { mutableStateOf("0") }
    var endText by remember { mutableStateOf("-1") }
    var durationText by remember { mutableStateOf("120") }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Song Remix", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Lade einen Song hoch, ändere Stil und Lyrics und erstelle eine neue Version direkt auf dem Smartphone.", color = Muted)
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.FileOpen, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text("Song auswählen", color = Color.Black)
        }
        if (!remixModelsReady) {
            OutlinedButton(onClick = onDownloadModels, enabled = !isDownloadingModels, modifier = Modifier.fillMaxWidth()) {
                if (isDownloadingModels) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Orange, strokeWidth = 2.dp)
                else Icon(Icons.Default.Download, null, tint = Orange)
                Spacer(Modifier.width(8.dp))
                Text(if (isDownloadingModels) "Remix-Modelle werden geladen …" else "Lokale Remix-Modelle herunterladen (ca. 1,1 GB)")
            }
        } else {
            Text("✓ Remix-Modelle installiert · Verarbeitung lokal", color = Color(0xFFB7E4C7), fontSize = 12.sp)
        }
        if (isRemixing || isDownloadingModels) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Orange)
            Text(status, color = Muted, fontSize = 12.sp)
        }
        if (hasAudioLoaded) {
            Column(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(currentTrack, color = Color.White, fontWeight = FontWeight.SemiBold)
                Slider(value = currentPosition.toFloat().coerceIn(0f, audioDuration.coerceAtLeast(1).toFloat()), onValueChange = { onSeek(it.toInt()) },
                    valueRange = 0f..audioDuration.coerceAtLeast(1).toFloat(), colors = SliderDefaults.colors(thumbColor = Orange, activeTrackColor = Orange))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(currentPosition), color = Muted, fontSize = 11.sp)
                    Text(formatTime(audioDuration), color = Muted, fontSize = 11.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onTogglePlayback, modifier = Modifier.weight(1f)) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Orange)
                    Spacer(Modifier.width(6.dp)); Text(if (isPlaying) "Pause" else "Weiter")
                }
                OutlinedButton(onClick = onStopPlayback, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Stop, null, tint = Orange); Spacer(Modifier.width(6.dp)); Text("Stopp")
                }
            }
        }
        if (files.isEmpty()) EmptyState("Noch keine Audiodateien importiert")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.name }) { file -> AudioFileRow(file, onPlay, onTrim) { selectedForRemix = file } }
        }
        Tile("REMIX-ABLAUF", "Song auswählen → Stil und Lyrics anpassen → neue Version lokal erzeugen. Das Original bleibt unverändert. Der gewählte Quellabschnitt dient als musikalische Vorlage.", Icons.Default.AutoAwesome)
    }
    selectedForRemix?.let { file ->
        AlertDialog(
            onDismissRequest = { selectedForRemix = null },
            title = { Text("Song neu interpretieren") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name, color = Muted, fontSize = 12.sp)
                    OutlinedTextField(value = remixStyle, onValueChange = { remixStyle = it }, label = { Text("Neuer Musikstil") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(value = remixLyrics, onValueChange = { remixLyrics = it }, label = { Text("Neue Lyrics (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startText, onValueChange = { startText = it.filter { c -> c.isDigit() || c == '.' }.take(8) }, label = { Text("Start (Sek.)") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = endText, onValueChange = { endText = it.filter { c -> c.isDigit() || c == '.' || c == '-' }.take(8) }, label = { Text("Ende (-1 = ganz)") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedTextField(value = durationText, onValueChange = { durationText = it.filter(Char::isDigit).take(3) }, label = { Text("Zieldauer (Sek.)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Text("Hinweis: Der Quellabschnitt wird als musikalischer Ausgangspunkt verwendet. MP3 und WAV werden unterstützt.", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = remixModelsReady && !isRemixing && startText.toDoubleOrNull() != null && endText.toDoubleOrNull() != null && durationText.toIntOrNull() != null,
                    onClick = {
                        val sourceEnd = endText.toDoubleOrNull() ?: -1.0
                        selectedForRemix = null
                        onRemix(file, remixStyle, remixLyrics, startText.toDoubleOrNull() ?: 0.0, sourceEnd, durationText.toIntOrNull() ?: 120)
                    }) { Text("Neue Version erstellen", color = Orange) }
            },
            dismissButton = { TextButton(onClick = { selectedForRemix = null }) { Text("Abbrechen") } }
        )
    }
}


@Composable
private fun MultitrackScreen(
    projects: List<File>,
    audioFiles: List<File>,
    activeProject: MixProject?,
    onCreateProject: () -> Unit,
    onOpenProject: (File) -> Unit,
    onAddTrack: (File) -> Unit,
    onUpdateTrack: (MixTrack) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onPlayTrack: (File) -> Unit,
    onPlayProject: (MixProject) -> Unit,
    onMixdown: (MixProject) -> Unit,
    onMp3Mixdown: (MixProject) -> Unit,
    onStopProject: () -> Unit,
    isMixPlaying: Boolean,
    refresh: Int
) {
    Column(
        Modifier.fillMaxSize().padding(18.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Mehrspur-Studio", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Audiodateien als einzelne Spuren anordnen und vorbereiten.", color = Muted)
        Button(onClick = onCreateProject, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.Add, null, tint = Color.Black)
            Spacer(Modifier.width(8.dp))
            Text("Neues Mehrspurprojekt", color = Color.Black)
        }
        if (projects.isNotEmpty()) {
            Text("GESPEICHERTE PROJEKTE", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            projects.forEach { file ->
                Row(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(12.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, null, tint = Orange)
                    Spacer(Modifier.width(8.dp))
                    Text(file.nameWithoutExtension, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                    TextButton(onClick = { onOpenProject(file) }) { Text("Öffnen", color = Orange) }
                }
            }
        }
        if (activeProject == null) {
            EmptyState("Öffne ein gespeichertes Projekt oder lege ein neues an.")
        } else {
            Divider(color = Color.White.copy(alpha = .10f))
            Text(activeProject.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("TIMELINE · " + activeProject.tracks.size + " SPUREN", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPlayProject(activeProject) }, enabled = activeProject.tracks.any { !it.muted }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color.Black)
                    Spacer(Modifier.width(5.dp))
                    Text("Gemeinsam abspielen", color = Color.Black, maxLines = 1)
                }
                OutlinedButton(onClick = onStopProject, enabled = isMixPlaying, modifier = Modifier.weight(.55f)) {
                    Icon(Icons.Default.Stop, null, tint = Orange)
                    Text("Stopp", color = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onMixdown(activeProject) },
                    enabled = activeProject.tracks.any { !it.muted } && !isMixPlaying,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.SaveAlt, null, tint = Orange)
                    Spacer(Modifier.width(5.dp))
                    Text("WAV", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onMp3Mixdown(activeProject) },
                    enabled = activeProject.tracks.any { !it.muted } && !isMixPlaying,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AudioFile, null, tint = Orange)
                    Spacer(Modifier.width(5.dp))
                    Text("MP3", maxLines = 1)
                }
            }
            if (activeProject.tracks.isEmpty()) EmptyState("Noch keine Spuren. Füge unten importierte Audiodateien hinzu.")
            activeProject.tracks.forEachIndexed { index, track ->
                val source = File(track.path)
                Column(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text((index + 1).toString() + ".", color = Orange, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(if (source.exists()) "Audiodatei verfügbar" else "Quelldatei fehlt", color = if (source.exists()) Muted else Color(0xFFFF8A80), fontSize = 10.sp)
                        }
                        IconButton(onClick = { if (source.exists()) onPlayTrack(source) }, enabled = source.exists()) {
                            Icon(Icons.Default.PlayArrow, null, tint = Orange)
                        }
                        IconButton(onClick = { onRemoveTrack(track.id) }) {
                            Icon(Icons.Default.DeleteOutline, null, tint = Muted)
                        }
                    }
                    Text("Position: " + String.format(java.util.Locale.ROOT, "%.1f", track.offsetMs / 1000f) + " s", color = Muted, fontSize = 11.sp)
                    Slider(value = track.offsetMs.toFloat(), onValueChange = { onUpdateTrack(track.copy(offsetMs = it.toInt())) }, valueRange = 0f..300000f, colors = SliderDefaults.colors(thumbColor = Orange, activeTrackColor = Orange))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Lautstärke", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Text((track.gain * 100).toInt().toString() + " %", color = Color.White, fontSize = 11.sp)
                    }
                    Slider(value = track.gain, onValueChange = { onUpdateTrack(track.copy(gain = it.coerceIn(0f, 2f))) }, valueRange = 0f..2f, colors = SliderDefaults.colors(thumbColor = Orange, activeTrackColor = Orange))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = track.muted, onCheckedChange = { onUpdateTrack(track.copy(muted = it)) }, colors = CheckboxDefaults.colors(checkedColor = Orange))
                        Text("Stumm", color = Muted, fontSize = 12.sp)
                        Spacer(Modifier.width(14.dp))
                        Checkbox(checked = track.solo, onCheckedChange = { onUpdateTrack(track.copy(solo = it)) }, colors = CheckboxDefaults.colors(checkedColor = Orange))
                        Text("Solo", color = Muted, fontSize = 12.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Pan", color = Muted, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(when { track.pan < -0.05f -> "L ${(-track.pan * 100).toInt()} %"; track.pan > 0.05f -> "R ${(track.pan * 100).toInt()} %"; else -> "Mitte" }, color = Color.White, fontSize = 11.sp)
                    }
                    Slider(value = track.pan, onValueChange = { onUpdateTrack(track.copy(pan = it.coerceIn(-1f, 1f))) }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Orange, activeTrackColor = Orange))
                }
            }
            Divider(color = Color.White.copy(alpha = .10f))
            Text("AUDIODATEI ALS SPUR HINZUFÜGEN", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (audioFiles.isEmpty()) EmptyState("Importiere zuerst Audiodateien im Tab Remix.")
            else audioFiles.forEach { file ->
                Row(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(11.dp)).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AudioFile, null, tint = Orange)
                    Spacer(Modifier.width(8.dp))
                    Text(file.name, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                    TextButton(onClick = { onAddTrack(file) }) { Text("＋ Spur", color = Orange) }
                }
            }
            Tile("WAV-MIXDOWN", "Exportiert aktive WAV-Spuren zu einer gemeinsamen Stereo-WAV-Datei mit Startposition, Lautstärke, Pan sowie Solo/Stumm. Unterstützt werden derzeit unkomprimierte 16-Bit-PCM-WAV-Dateien. MP3, FLAC und M4A müssen vorher in WAV umgewandelt werden.", Icons.Default.Info)
        }
    }
}

@Composable
private fun VoicesScreen(
    files: List<File>,
    models: Map<String, List<File>>,
    onImport: () -> Unit,
    onImportModel: (String) -> Unit,
    refresh: Int
) {
    val slots = listOf(
        Triple("synth", "Synthesizer", "Das eigentliche RVC-Stimmenmodell"),
        Triple("hubert", "HuBERT / ContentVec", "Extrahiert Sprachmerkmale aus dem Audiomaterial"),
        Triple("pitch", "RMVPE / Pitch", "Ermittelt Tonhöhe und Gesangsverlauf")
    )
    Column(
        Modifier.fillMaxSize().padding(18.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Deine Stimmen", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Applio-Dateien und Android-kompatible RVC-Modelle getrennt verwalten.", color = Muted)
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.Add, null, tint = Color.Black)
            Spacer(Modifier.width(8.dp))
            Text("Applio-Dateien importieren", color = Color.Black)
        }
        Text("Applio .pth/.index und Konfigurationsdateien werden als Quelldateien aufbewahrt.", color = Muted, fontSize = 11.sp)
        if (files.isEmpty()) EmptyState("Noch keine Applio-Dateien importiert")
        else {
            Text("IMPORTIERTE QUELLDATEIEN", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            files.forEach { file -> FileRow(file, Icons.Default.RecordVoiceOver) }
        }
        Divider(color = Color.White.copy(alpha = .08f))
        Text("ON-DEVICE RVC-MODELLE", color = Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Für die lokale Umwandlung werden drei passende ONNX-Modelle benötigt.", color = Muted, fontSize = 12.sp)
        slots.forEach { (key, title, description) ->
            Column(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(14.dp)).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(description, color = Muted, fontSize = 11.sp)
                val selected = models[key].orEmpty()
                if (selected.isEmpty()) Text("Noch kein Modell hinterlegt", color = Muted, fontSize = 12.sp)
                else selected.forEach { Text("✓ ${it.name} · ${it.length() / 1024 / 1024} MB", color = Color(0xFFB7E4C7), fontSize = 12.sp) }
                OutlinedButton(onClick = { onImportModel(key) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FolderOpen, null, tint = Orange)
                    Spacer(Modifier.width(8.dp))
                    Text("ONNX-Datei auswählen")
                }
            }
        }
        Tile("MODELLKOMPATIBILITÄT", "Eine Applio-.pth-Datei ist noch kein Android-Laufzeitmodell. Für diesen RVC-Pfad werden exportierte ONNX-Modelle für Synth, HuBERT und RMVPE benötigt. Die Umwandlung selbst wird erst nach Integration und Prüfung der Inferenz-Engine freigeschaltet.", Icons.Default.Info)
    }
}

@Composable
private fun ProjectsScreen(files: List<File>, onCreate: () -> Unit, refresh: Int) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Projekte", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.Add, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text("Neues Projekt", color = Color.Black)
        }
        if (files.isEmpty()) EmptyState("Deine lokalen Projekte erscheinen hier")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(files, key = { it.name }) { file -> FileRow(file, Icons.Default.FolderOpen) } }
    }
}


@Composable
private fun AudioFileRow(file: File, onPlay: (File) -> Unit, onTrim: (File, Double, Double) -> Unit, onRemix: (File) -> Unit) {
    var showTrim by remember(file.name) { mutableStateOf(false) }
    var startText by remember(file.name) { mutableStateOf("0") }
    var endText by remember(file.name) { mutableStateOf("30") }
    Row(
        Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(13.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.AudioFile, null, tint = Orange)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(String.format(java.util.Locale.getDefault(), "%.1f MB", file.length() / 1024f / 1024f), color = Muted, fontSize = 11.sp)
        }
        TextButton(onClick = { onRemix(file) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Remix", color = Orange, fontSize = 11.sp) }
        IconButton(onClick = { showTrim = true }) {
            Icon(Icons.Default.ContentCut, contentDescription = "Audio schneiden", tint = Orange)
        }
        IconButton(onClick = { onPlay(file) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Abspielen", tint = Orange)
        }
    }
    if (showTrim) {
        AlertDialog(
            onDismissRequest = { showTrim = false },
            title = { Text("Audio schneiden") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name, color = Muted, fontSize = 12.sp)
                    Text("Start- und Endpunkt in Sekunden. Der Ausschnitt wird als neue M4A-Datei gespeichert.", fontSize = 13.sp)
                    OutlinedTextField(value = startText, onValueChange = { startText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) }, label = { Text("Start (Sekunden)") }, singleLine = true)
                    OutlinedTextField(value = endText, onValueChange = { endText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) }, label = { Text("Ende (Sekunden)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val start = startText.toDoubleOrNull()
                    val end = endText.toDoubleOrNull()
                    if (start != null && end != null && start >= 0.0 && end > start) {
                        showTrim = false
                        onTrim(file, start, end)
                    }
                }) { Text("Schnitt exportieren", color = Orange) }
            },
            dismissButton = { TextButton(onClick = { showTrim = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun FileRow(file: File, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(13.dp)).padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Orange); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("${file.length() / 1024 / 1024} MB", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Tile(title: String, body: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(15.dp)).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Orange, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(12.dp))
        Column { Text(title, color = Orange, fontWeight = FontWeight.Bold, fontSize = 11.sp); Text(body, color = Muted, fontSize = 13.sp) }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(14.dp)).padding(22.dp), contentAlignment = Alignment.Center) { Text(text, color = Muted) }
}


private fun formatTime(milliseconds: Int): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0) / 1000)
    return String.format(java.util.Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}
