// Caminho: app/src/main/java/com/example/offplayer/MainActivity.kt
package com.example.offplayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun scheme(bg: Long, card: Long, main: Long, accent: Long) = darkColorScheme(
    background = Color(bg), surface = Color(bg),
    surfaceVariant = Color(card), surfaceContainerHigh = Color(card), surfaceContainerHighest = Color(card),
    primary = Color(main), secondary = Color(accent), onPrimary = Color(bg),
    onBackground = Color(0xFFF2EFE9), onSurface = Color(0xFFF2EFE9)
)

private val themes = listOf(
    scheme(0xFF06170F, 0xFF10291C, 0xFF39FF88, 0xFFA7F3C5), // Verde
    scheme(0xFF000000, 0xFF101418, 0xFF8FD3FF, 0xFFCBE9FF), // AMOLED azul
    scheme(0xFF17100C, 0xFF2A1C14, 0xFFC1121F, 0xFFE0A526), // Faroeste
    scheme(0xFF0D0820, 0xFF1D1240, 0xFFFF2BD6, 0xFF00F0FF)  // Cavalos / Festa
)

data class Entry(val name: String, val id: String, val isDir: Boolean)

private val audioExt = listOf("mp3", "flac", "wav", "m4a", "ogg")

private fun list(ctx: Context, tree: Uri, id: String): List<Entry> {
    val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
    val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    val out = mutableListOf<Entry>()
    ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(1) ?: continue
            val dir = c.getString(2) == Document.MIME_TYPE_DIR
            if (dir || name.substringAfterLast('.', "").lowercase() in audioExt)
                out.add(Entry(name, c.getString(0), dir))
        }
    }
    return out.sortedWith(compareBy<Entry> { !it.isDir }.thenBy { it.name.lowercase() })
}

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var future: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
            MaterialTheme(colorScheme = themes[theme]) {
                Surface(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalHorses provides (theme == 3)) {
                        App(controller) {
                            theme = (theme + 1) % themes.size
                            prefs.edit().putInt("theme", theme).apply()
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener(
            { if (!f.isCancelled) controller = runCatching { f.get() }.getOrNull() },
            ContextCompat.getMainExecutor(this)
        )
    }

    override fun onStop() {
        controller = null
        future?.let { MediaController.releaseFuture(it) }
        super.onStop()
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, onTheme: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconBtn(Icons.Default.ArrowBack, "Voltar", onBack)
        Text(
            title, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge
        )
        actions()
        IconBtn(Icons.Default.Palette, "Trocar tema", onTheme)
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = MaterialTheme.colorScheme.primary) }
}

@Composable
fun App(player: MediaController?, onTheme: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var root by remember { mutableStateOf(prefs.getString("root", null)) }
    var stack by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var newName by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    var canVisualize by remember { mutableStateOf(false) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        canVisualize = it[Manifest.permission.RECORD_AUDIO] == true
    }
    LaunchedEffect(Unit) {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        permissions.launch(wanted.toTypedArray())
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs.edit().putString("root", uri.toString()).apply()
            stack = arrayListOf()
            root = uri.toString()
        }
    }

    val tree = root?.let { Uri.parse(it) }
    val current = stack.lastOrNull() ?: tree?.let { DocumentsContract.getTreeDocumentId(it) }

    LaunchedEffect(root, current, reload) {
        entries = emptyList()
        if (tree != null && current != null) entries = withContext(Dispatchers.IO) {
            runCatching { list(ctx, tree, current) }.getOrDefault(emptyList())
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (showPlayer && player != null) {
            BackHandler { showPlayer = false }
            TopBar("Tocando agora", { showPlayer = false }, onTheme)
            PlayerScreen(player, canVisualize)
            return@Column
        }
        val up = { stack = ArrayList(stack.dropLast(1)) }
        BackHandler(stack.isNotEmpty(), up)
        val title = current?.substringAfterLast('/')?.substringAfterLast(':')?.ifEmpty { "Início" } ?: "OffPlayer"
        TopBar(title, if (stack.isEmpty()) null else up, onTheme) {
            if (tree != null) IconBtn(Icons.Default.CreateNewFolder, "Nova pasta") { newName = "" }
            IconBtn(Icons.Default.FolderOpen, "Escolher pasta raiz") { picker.launch(null) }
        }
        LazyColumn(Modifier.weight(1f)) {
            if (entries.isEmpty()) item {
                Text(
                    if (tree == null) "Toque no ícone de pasta aberta para escolher sua pasta de músicas."
                    else "Nenhuma pasta ou áudio aqui.",
                    Modifier.padding(24.dp)
                )
            }
            items(entries, key = { it.id }) { e ->
                ListItem(
                    headlineContent = { Text(e.name) },
                    leadingContent = {
                        Icon(
                            if (e.isDir) Icons.Default.Folder else Icons.Default.MusicNote, null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                    modifier = Modifier.clickable {
                        if (e.isDir) stack = ArrayList(stack + e.id)
                        else if (player != null && tree != null) {
                            val songs = entries.filter { !it.isDir }
                            val items = songs.map {
                                MediaItem.Builder()
                                    .setMediaId(DocumentsContract.buildDocumentUriUsingTree(tree, it.id).toString())
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setDisplayTitle(it.name.substringBeforeLast('.')).build()
                                    )
                                    .build()
                            }
                            player.setMediaItems(items, songs.indexOf(e), 0L)
                            player.prepare()
                            player.play()
                            showPlayer = true
                        }
                    }
                )
            }
        }
        if (player != null && player.mediaItemCount > 0) {
            Button({ showPlayer = true }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Abrir player") }
        }
    }

    newName?.let { name ->
        AlertDialog(
            onDismissRequest = { newName = null },
            title = { Text("Nova subpasta") },
            text = { OutlinedTextField(name, { newName = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    if (name.isNotBlank() && tree != null && current != null) {
                        val ok = runCatching {
                            DocumentsContract.createDocument(
                                ctx.contentResolver,
                                DocumentsContract.buildDocumentUriUsingTree(tree, current),
                                Document.MIME_TYPE_DIR, name.trim()
                            )
                        }.getOrNull() != null
                        if (!ok) Toast.makeText(ctx, "Não foi possível criar a pasta", Toast.LENGTH_SHORT).show()
                        reload++
                    }
                    newName = null
                }) { Text("Criar") }
            },
            dismissButton = { TextButton({ newName = null }) { Text("Cancelar") } }
        )
    }
}
Count > 0) {
            Button({ showPlayer = true }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Abrir player") }
        }
    }

    newName?.let { name ->
        AlertDialog(
            onDismissRequest = { newName = null },
            title = { Text("Nova subpasta") },
            text = { OutlinedTextField(name, { newName = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    if (name.isNotBlank() && tree != null && current != null) {
                        val ok = runCatching {
                            DocumentsContract.createDocument(
                                ctx.contentResolver,
                                DocumentsContract.buildDocumentUriUsingTree(tree, current),
                                Document.MIME_TYPE_DIR, name.trim()
                            )
                        }.getOrNull() != null
                        if (!ok) Toast.makeText(ctx, "Não foi possível criar a pasta", Toast.LENGTH_SHORT).show()
                        reload++
                    }
                    newName = null
                }) { Text("Criar") }
            },
            dismissButton = { TextButton({ newName = null }) { Text("Cancelar") } }
        )
    }
}
