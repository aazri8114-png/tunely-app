package com.azrinotdev.tunely

import android.Manifest
import android.content.ContentUris
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors

private val Bg = Color(0xFF080B0D)
private val Mint = Color(0xFF39F5A6)
private val Cyan = Color(0xFF00C7D9)
private val Muted = Color(0xFF91A0A5)
data class Track(val id: Long, val title: String, val artist: String, val uri: Uri)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { TunelyApp() } }
}

@Composable
fun TunelyApp() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var page by remember { mutableStateOf("Home") }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var current by remember { mutableStateOf<Track?>(null) }
    var query by remember { mutableStateOf("") }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var playing by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf(false) }
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun scan() {
        val found = mutableListOf<Track>()
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        ctx.contentResolver.query(base, cols, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            while (c.moveToNext()) found.add(Track(c.getLong(id), c.getString(title) ?: "Unknown", c.getString(artist) ?: "Unknown artist", ContentUris.withAppendedId(base, c.getLong(id))))
        }
        tracks = found
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scan() }
    LaunchedEffect(Unit) { if (ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED) scan() else permissionLauncher.launch(permission) }
    DisposableEffect(ctx) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({ controller = future.get() }, MoreExecutors.directExecutor())
        onDispose { MediaController.releaseFuture(future) }
    }
    fun play(track: Track) {
        current = track
        controller?.apply {
            setMediaItem(MediaItem.Builder().setUri(track.uri).setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build()).build())
            prepare(); play()
        }
        playing = true; page = "Player"
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Color(0xFF172126), primary = Mint, secondary = Cyan)) {
        Column(Modifier.fillMaxSize().background(Bg)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(43.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Mint, Cyan))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = Bg, modifier = Modifier.size(27.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("TUNELY", fontWeight = FontWeight.Black, fontSize = 20.sp, letterSpacing = 2.sp)
                    Text("YOUR SOUND. YOUR SPACE.", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                }
                IconButton(onClick = { login = true }) { Icon(Icons.Rounded.AccountCircle, "Account") }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                "Home" -> Home(tracks, ::play) { page = "Search" }
                "Search" -> {
                    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                        Text("Search", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Songs, artists...") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true)
                        LazyColumn { items(tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }) { TrackRow(it) { play(it) } } }
                    }
                }
                "Library" -> {
                    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                        Text("Your Library", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Text("${tracks.size} local tracks", color = Muted)
                        LazyColumn { items(tracks) { TrackRow(it) { play(it) } } }
                    }
                }
                "Player" -> Player(current, playing, { if (controller?.isPlaying == true) controller?.pause() else controller?.play(); playing = controller?.isPlaying == true }, {
                    val i = tracks.indexOf(current); if (tracks.isNotEmpty()) play(tracks[(i + 1).mod(tracks.size)])
                })
                "Chords" -> Chords()
                "About" -> About()
            }
            }

            Row(Modifier.fillMaxWidth().background(Color(0xF20D1316)).navigationBarsPadding().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Home", "Search", "Library", "Chords", "About").forEach { name ->
                    Column(Modifier.clickable { page = name }.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val icon = when(name) { "Home" -> Icons.Rounded.Home; "Search" -> Icons.Rounded.Search; "Library" -> Icons.Rounded.LibraryMusic; "Chords" -> Icons.Rounded.MusicNote; else -> Icons.Rounded.Info }
                        Icon(icon, null, tint = if (page == name) Mint else Muted)
                        Text(name, fontSize = 9.sp, color = if (page == name) Mint else Muted)
                    }
                }
            }
        }
        if (login) AlertDialog(onDismissRequest = { login = false }, title = { Text("Welcome to Tunely") }, text = { Text("Sign-in is optional. Continue as a guest to listen to local music. Online account sync can be added later.") }, confirmButton = { TextButton(onClick = { login = false }) { Text("Continue as guest") } }, dismissButton = { TextButton(onClick = { login = false }) { Text("Close") } })
    }
}

@Composable
private fun Home(tracks: List<Track>, play: (Track) -> Unit, browse: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item { Text("GOOD MUSIC,", color = Muted, fontSize = 12.sp, letterSpacing = 2.sp); Text("GOOD MOOD.", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold); Text("Find the sound that moves you.", color = Muted) }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(27.dp)).background(Brush.linearGradient(listOf(Color(0xFF153C36), Color(0xFF07333B), Color(0xFF101B28)))).clickable { browse() }.padding(22.dp)) {
                Text("YOUR MUSIC", color = Mint, letterSpacing = 2.sp, fontSize = 11.sp)
                Text("No limits.\\nJust listen.", fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 31.sp)
                Text("Explore your library  →", color = Color.White)
            }
        }
        item { Text("YOUR DEVICE  •  ${tracks.size} TRACKS", fontWeight = FontWeight.Bold) }
        if (tracks.isEmpty()) item { Glass { Text("Your library is waiting", fontWeight = FontWeight.Bold); Text("Allow audio access and add music files to your device.", color = Muted) } }
        else items(tracks.take(12)) { TrackRow(it) { play(it) } }
        item { Glass { Text("A space for every sound.", fontSize = 19.sp, fontWeight = FontWeight.Bold); Text("Online full-length music requires a licensed streaming provider. Local tracks play in full.", color = Muted) } }
    }
}
@Composable private fun TrackRow(track: Track, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).clickable { onClick() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(47.dp).clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C6956), Color(0xFF15536C)))), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, null, tint = Mint) }
        Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(track.artist, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Rounded.PlayCircle, null, tint = Mint)
    }
}
@Composable private fun Player(track: Track?, playing: Boolean, toggle: () -> Unit, next: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(25.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("NOW PLAYING", color = Muted, letterSpacing = 2.sp)
        Spacer(Modifier.height(25.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(Mint, Cyan, Color(0xFF123D4B)))), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.GraphicEq, null, tint = Bg, modifier = Modifier.size(145.dp)) }
        Spacer(Modifier.height(25.dp)); Text(track?.title ?: "Choose a track", fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1); Text(track?.artist ?: "Your library is ready", color = Muted)
        Spacer(Modifier.height(25.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = toggle, modifier = Modifier.size(68.dp).background(Brush.linearGradient(listOf(Mint, Cyan)), CircleShape)) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Bg, modifier = Modifier.size(38.dp)) }
            Spacer(Modifier.width(28.dp)); IconButton(onClick = next) { Icon(Icons.Rounded.SkipNext, null, modifier = Modifier.size(35.dp)) }
        }
        Text("Background playback supported", color = Muted, fontSize = 12.sp)
    }
}
@Composable private fun Chords() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Guitar Studio", fontSize = 30.sp, fontWeight = FontWeight.Bold); Text("Chord workspace", color = Muted)
        Glass {
            Text("CHORD REFERENCE", color = Mint, fontSize = 11.sp, letterSpacing = 2.sp)
            Text("Common guitar chords", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) { listOf("C","G","D","A","E","Am","Em","Dm").forEach { Text(it, Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF26383D)).padding(16.dp), color = Mint, fontWeight = FontWeight.Bold) } }
        }
        Glass { Text("SONG CHORDS", color = Mint); Text("Manual chord sheet", fontWeight = FontWeight.Bold); Text("Add chord progressions here. Automatic time-synced chords need a licensed chord data source.", color = Muted) }
    }
}
@Composable private fun About() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("About Tunely", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Glass {
            Text("TUNELY", fontSize = 25.sp, color = Mint, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text("Music is yours. Feel every beat.", color = Muted)
            Text("Developer", color = Muted); Text("azrinotdev", fontWeight = FontWeight.Bold)
            Text("TikTok", color = Muted); Text("@realajriinii")
            Text("Telegram", color = Muted); Text("@nobledevelopment")
            Text("Version 1.0.0", color = Muted)
        }
    }
}
@Composable private fun Glass(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp)).background(Brush.linearGradient(listOf(Color(0xFF1B262A), Color(0xFF11191D)))).padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}
