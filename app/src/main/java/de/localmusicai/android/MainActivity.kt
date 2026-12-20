package de.localmusicai.android

import android.net.Uri
import android.media.MediaPlayer
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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

    private fun playAudio(file: File) {
        runCatching {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener {
                    it.start()
                    status = "Wiedergabe: ${file.name}"
                    refresh++
                }
                setOnCompletionListener {
                    status = "Wiedergabe beendet: ${file.name}"
                    refresh++
                    it.release()
                    mediaPlayer = null
                }
                setOnErrorListener { player, _, _ ->
                    status = "Audio konnte nicht wiedergegeben werden."
                    player.release()
                    mediaPlayer = null
                    true
                }
                prepareAsync()
            }
            status = "Lade Audio: ${file.name}"
        }.onFailure {
            status = "Wiedergabefehler: ${it.message}"
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    override fun onDestroy() {
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }

    private val audioPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importFile(it, false) }
    }
    private val voicePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importFile(it, true) }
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
        MaterialTheme(colorScheme = darkColorScheme(primary = Orange, background = Bg, surface = CardBg)) {
            Scaffold(
                containerColor = Bg,
                bottomBar = {
                    NavigationBar(containerColor = CardBg) {
                        listOf("Studio", "Remix", "Stimmen", "Projekte").forEach { label ->
                            val icon = when (label) {
                                "Studio" -> Icons.Default.AutoAwesome
                                "Remix" -> Icons.Default.GraphicEq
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
                        "Studio" -> StudioScreen(onImport = { audioPicker.launch(arrayOf("audio/*")) })
                        "Remix" -> RemixScreen(store.audio(), onImport = { audioPicker.launch(arrayOf("audio/*")) }, onPlay = { playAudio(it) }, refresh)
                        "Stimmen" -> VoicesScreen(store.voices(), onImport = { voicePicker.launch(arrayOf("*/*")) }, refresh)
                        else -> ProjectsScreen(store.projects(), onCreate = { lifecycleScope.launch(Dispatchers.IO) { store.createProject(); withContext(Dispatchers.Main) { refresh++ } } }, refresh)
                    }
                    Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun StudioScreen(onImport: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Deine Musik. Deine Regeln.", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Ein lokales Musikstudio für Songideen, Remixes und eigene Stimmen.", color = Muted)
        Tile("SONG STUDIO", "Songgenerierung ist als Bereich vorbereitet. Eine kompatible Offline-Musik-Engine wird noch integriert.", Icons.Default.AutoAwesome)
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.AudioFile, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text("Audiodatei importieren", color = Color.Black)
        }
        Tile("OFFLINE FIRST", "Deine importierten Dateien werden im privaten App-Speicher abgelegt.", Icons.Default.Lock)
    }
}

@Composable
private fun RemixScreen(files: List<File>, onImport: () -> Unit, onPlay: (File) -> Unit, refresh: Int) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Song Remix", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Importiere MP3, WAV, FLAC, M4A, AAC, OGG oder OPUS.", color = Muted)
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.FileOpen, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text("Song auswählen", color = Color.Black)
        }
        if (files.isEmpty()) EmptyState("Noch keine Audiodateien importiert")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.name }) { file -> AudioFileRow(file, onPlay) }
        }
        Tile("REMIX-ENGINE", "Stilübertragung und Neuarrangement sind noch nicht aktiviert.", Icons.Default.AutoAwesome)
    }
}

@Composable
private fun VoicesScreen(files: List<File>, onImport: () -> Unit, refresh: Int) {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Deine Stimmen", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Applio/RVC-Dateien importieren. Applio selbst muss nicht installiert werden.", color = Muted)
        Button(onClick = onImport, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) {
            Icon(Icons.Default.Add, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text("Stimmen-Dateien importieren", color = Color.Black)
        }
        Text("Unterstützte Dateien: .pth, .index, .onnx, .json, .txt, .yaml", color = Muted, fontSize = 11.sp)
        if (files.isEmpty()) EmptyState("Noch keine Stimmen importiert")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(files, key = { it.name }) { file -> FileRow(file, Icons.Default.RecordVoiceOver) } }
        Tile("WICHTIG", "Die Dateien werden gespeichert und angezeigt. Für die tatsächliche Stimmenumwandlung fehlt noch eine kompatible Android-RVC-Engine.", Icons.Default.Info)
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
private fun AudioFileRow(file: File, onPlay: (File) -> Unit) {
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
        IconButton(onClick = { onPlay(file) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Abspielen", tint = Orange)
        }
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
