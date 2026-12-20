package de.localmusicai.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

private val Background = Color(0xFF101113)
private val SurfaceDark = Color(0xFF1B1D21)
private val SurfaceRaised = Color(0xFF24272C)
private val Orange = Color(0xFFFF7A1A)
private val TextMain = Color(0xFFF4F4F4)
private val TextMuted = Color(0xFF9A9DA3)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LocalMusicTheme { MusicApp() } }
    }
}

@Composable
private fun LocalMusicTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Orange,
        secondary = Color(0xFFFFA45C),
        background = Background,
        surface = SurfaceDark,
        onPrimary = Color.Black,
        onBackground = TextMain,
        onSurface = TextMain
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

private enum class Destination(val label: String) {
    CREATE("Studio"), REMIX("Remix"), VOICES("Stimmen"), PROJECTS("Projekte")
}

@Composable
private fun MusicApp() {
    var selected by remember { mutableStateOf(Destination.CREATE) }
    var importedName by remember { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("Pop") }
    var mood by remember { mutableStateOf("Energetisch") }
    var voice by remember { mutableStateOf("Gesang") }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { importedName = it.lastPathSegment ?: "Audiodatei ausgewählt" }
    }

    Scaffold(
        containerColor = Background,
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark, contentColor = TextMain) {
                Destination.entries.forEach { destination ->
                    val icon = when (destination) {
                        Destination.CREATE -> Icons.Default.AutoAwesome
                        Destination.REMIX -> Icons.Default.GraphicEq
                        Destination.VOICES -> Icons.Default.RecordVoiceOver
                        Destination.PROJECTS -> Icons.Default.FolderOpen
                    }
                    NavigationBarItem(
                        selected = selected == destination,
                        onClick = { selected = destination },
                        icon = { Icon(icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Orange,
                            selectedTextColor = Orange,
                            indicatorColor = Orange.copy(alpha = 0.14f),
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().background(Background).padding(padding)
        ) {
            TopHeader()
            when (selected) {
                Destination.CREATE -> CreateScreen(
                    prompt, { prompt = it }, lyrics, { lyrics = it },
                    style, { style = it }, mood, { mood = it }, voice, { voice = it }
                )
                Destination.REMIX -> RemixScreen(importedName) { audioPicker.launch(arrayOf("audio/*")) }
                Destination.VOICES -> VoicesScreen()
                Destination.PROJECTS -> ProjectsScreen()
            }
        }
    }
}

@Composable
private fun TopHeader() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).background(Orange, RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.GraphicEq, null, tint = Color.Black) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("LOCAL MUSIC", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("AI Studio", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        Icon(Icons.Default.Tune, contentDescription = "Einstellungen", tint = Orange)
    }
}

@Composable
private fun CreateScreen(
    prompt: String, onPrompt: (String) -> Unit,
    lyrics: String, onLyrics: (String) -> Unit,
    style: String, onStyle: (String) -> Unit,
    mood: String, onMood: (String) -> Unit,
    voice: String, onVoice: (String) -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Deine Musik. Deine Regeln.", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Erstelle neue Songideen direkt auf deinem Gerät.", color = TextMuted, fontSize = 13.sp)
            }
        }
        item {
            SectionCard("SONG-IDEE") {
                OutlinedTextField(
                    value = prompt, onValueChange = onPrompt,
                    modifier = Modifier.fillMaxWidth(), minLines = 3,
                    placeholder = { Text("Beschreibe deinen Song, z. B. kraftvoller Synth-Pop mit großem Refrain …") },
                    colors = fieldColors()
                )
            }
        }
        item {
            SectionCard("STIL & STIMMUNG") {
                ChoiceRow("Musikstil", style, listOf("Pop", "Rock", "EDM", "Hip-Hop", "Schlager", "Ambient")) { onStyle(it) }
                Spacer(Modifier.height(8.dp))
                ChoiceRow("Stimmung", mood, listOf("Energetisch", "Emotional", "Düster", "Entspannt", "Episch")) { onMood(it) }
                Spacer(Modifier.height(8.dp))
                ChoiceRow("Gesang", voice, listOf("Gesang", "Weiblich", "Männlich", "Instrumental")) { onVoice(it) }
            }
        }
        item {
            SectionCard("EIGENER SONGTEXT") {
                OutlinedTextField(
                    value = lyrics, onValueChange = onLyrics,
                    modifier = Modifier.fillMaxWidth(), minLines = 4,
                    placeholder = { Text("Hier kannst du deinen eigenen Liedtext einfügen …") },
                    colors = fieldColors()
                )
            }
        }
        item {
            Button(
                onClick = { },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = Color.Black)
            ) {
                Icon(Icons.Default.AutoAwesome, null)
                Spacer(Modifier.width(9.dp))
                Text("SONG GENERIEREN", fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
            }
            Text("Musikgenerierung wird mit der lokalen KI-Engine ergänzt.", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
        }
    }
}

@Composable
private fun RemixScreen(importedName: String?, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Song Remix", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Importiere einen Song und bereite ihn für eine neue Version vor.", color = TextMuted)
        SectionCard("AUDIOQUELLE") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AudioFile, null, tint = Orange, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(importedName ?: "Noch kein Song ausgewählt", color = TextMain, fontWeight = FontWeight.SemiBold)
                    Text("MP3 · WAV · FLAC · M4A", color = TextMuted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.FileOpen, null)
                Spacer(Modifier.width(8.dp))
                Text("Audiodatei importieren")
            }
        }
        SectionCard("REMIX-EINSTELLUNGEN") {
            Text("Neue Stilrichtung und Erhalt von Melodie und Songstruktur werden hier später festgelegt.", color = TextMuted)
        }
    }
}

@Composable
private fun VoicesScreen() {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Deine Stimmen", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Lokale RVC-Stimmenmodelle verwalten und für Songs auswählen.", color = TextMuted)
        SectionCard("STIMMENBIBLIOTHEK") {
            Icon(Icons.Default.RecordVoiceOver, null, tint = Orange, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text("Noch keine Stimmen importiert", color = TextMain, fontWeight = FontWeight.SemiBold)
            Text("Import von Applio/RVC-Modell-Dateien (.pth) und optionalen Index-Dateien ist vorgesehen. Kompatibilität wird vor der Verwendung geprüft.", color = TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Stimmenmodell importieren")
            }
        }
        SectionCard("HINWEIS") {
            Text("Applio wird nicht auf Android installiert. Die Stimmenumwandlung benötigt eine passende lokale Android-RVC-Engine.", color = TextMuted)
        }
    }
}

@Composable
private fun ProjectsScreen() {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Projekte", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        SectionCard("LOKALE PROJEKTE") {
            Icon(Icons.Default.FolderOpen, null, tint = Orange, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text("Deine Musikprojekte erscheinen hier.", color = TextMuted)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(SurfaceDark, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    ) {
        Text(title, color = Orange, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        content()
    }
}

@Composable
private fun ChoiceRow(label: String, selected: String, options: List<String>, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMuted, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Box {
            OutlinedButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Text(selected, color = TextMain)
                Icon(Icons.Default.ArrowDropDown, null, tint = Orange)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onSelected(option); expanded = false })
                }
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Orange,
    unfocusedBorderColor = SurfaceRaised,
    focusedLabelColor = Orange,
    cursorColor = Orange,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain
)
