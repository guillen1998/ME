package dev.apkforge.app.ui.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import dev.apkforge.app.ui.SidePanelItem
import androidx.compose.material.icons.filled.MenuOpen
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.apkforge.app.ApkForgeApp
import dev.apkforge.app.core.Installer
import dev.apkforge.app.core.ResultKind
import dev.apkforge.app.core.Storage
import dev.apkforge.app.core.TaskRunner
import dev.apkforge.app.core.Workers
import dev.apkforge.app.core.Workspace
import dev.apkforge.app.core.humanSize
import dev.apkforge.app.ui.Accent
import dev.apkforge.app.ui.AccentWarm
import dev.apkforge.app.ui.Ok
import dev.apkforge.app.ui.Pill
import dev.apkforge.engine.ApkProject
import dev.apkforge.engine.ApkSigning
import dev.apkforge.engine.BuildOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TEXT_EXT = setOf(
    "smali", "xml", "java", "kt", "json", "txt", "md", "properties", "yml", "yaml", "html", "htm", "css", "js",
    "gradle", "kts", "cfg", "conf", "ini", "log", "csv", "pro", "sh", "py", "mf", "sf", "svg", "plist", "toml",
)

fun isTextFile(f: File): Boolean {
    val ext = f.extension.lowercase()
    if (ext in TEXT_EXT) return true
    if (f.length() > 4 * 1024 * 1024) return false
    // Sin extensión conocida: miramos si los primeros bytes parecen texto.
    return runCatching {
        val buf = ByteArray(1024)
        val n = f.inputStream().use { it.read(buf) }
        n <= 0 || (0 until n).none { buf[it] == 0.toByte() }
    }.getOrDefault(false)
}

private object FileClipboard {
    var files: List<File> = emptyList()
    var cut = false
}

/** Busca hacia arriba la raíz de un proyecto de ApkForge. */
fun findProjectRoot(dir: File): File? {
    var d: File? = dir
    while (d != null) {
        if (ApkProject.isProject(d)) return d
        d = d.parentFile
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FileBrowserScreen(
    startPath: String?,
    onOpenApk: (File) -> Unit,
    onOpenEditor: (File) -> Unit,
    onOpenBinary: (File) -> Unit,
    onOpenJava: (File) -> Unit,
    onSearch: (File) -> Unit,
    onScan: (File) -> Unit,
    onAgent: (File) -> Unit,
    onApps: () -> Unit,
    onProjects: () -> Unit = {},
    onSettings: () -> Unit,

    onBackups: (File) -> Unit = {},
) {
    val ctx = LocalContext.current
    val prefs = ApkForgeApp.prefs
    val scope = rememberCoroutineScope()

    var path by rememberSaveable {
        mutableStateOf(startPath ?: prefs.lastDir.takeIf { File(it).isDirectory } ?: Workspace.storage.absolutePath)
    }
    val dir = File(path)
    var refresh by remember { mutableIntStateOf(0) }
    var hasAccess by remember { mutableStateOf(Storage.hasAllFilesAccess(ctx)) }
    var showHidden by remember { mutableStateOf(prefs.showHidden) }
    var menuOpen by remember { mutableStateOf(false) }
    var showLeft by rememberSaveable { mutableStateOf(true) }
    var sortMode by remember { mutableStateOf(prefs.sortMode) }
    var foldersFirst by remember { mutableStateOf(prefs.foldersFirst) }
    var showSort by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<File?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // "newFolder", "newFile", "rename", "delete"
    var clipboardCount by remember { mutableIntStateOf(FileClipboard.files.size) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = Storage.hasAllFilesAccess(ctx); refresh++
    }

    // Al volver de Ajustes (permiso de archivos) o del editor, refrescamos.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            hasAccess = Storage.hasAllFilesAccess(ctx); refresh++
            if (hasAccess) Workspace.init()
        }
    }
    LaunchedEffect(path) { prefs.lastDir = path }

    val entries by produceState<List<File>?>(null, path, refresh, showHidden, sortMode, foldersFirst) {
        value = withContext(Workers.dispatcher) {
            dir.listFiles()?.filter { showHidden || !it.name.startsWith(".") }
                ?.let { dev.apkforge.app.core.FileSort.sort(it, sortMode, foldersFirst) }
                ?: emptyList()
        }
    }
    val projectRoot = remember(path) { findProjectRoot(dir) }
    val storageRoot = Workspace.storage.absolutePath

    BackHandler(enabled = path != storageRoot && dir.parentFile != null) {
        path = dir.parentFile!!.absolutePath
    }

    var exportFor by remember { mutableStateOf<File?>(null) }
    fun buildProject(root: File) { exportFor = root }
    exportFor?.let { root ->
        val info = remember(root) { runCatching { ApkProject.readInfo(root) }.getOrNull() }
        dev.apkforge.app.ui.ExportApkDialog(
            defaultName = Workspace.exportName(info?.packageName ?: root.name),
            detail = "Compila el proyecto “${root.name}” (solo re-ensambla los dex que cambiaste).",
            onDismiss = { exportFor = null },
            project = root,
        ) { out ->
            TaskRunner.run("Exportando ${out.name}", ResultKind.APK, project = root) { log ->
                prefs.exportProject(root, out, log)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (path != storageRoot && dir.parentFile != null) {
                        IconButton(onClick = { path = dir.parentFile!!.absolutePath }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Subir")
                        }
                    }
                },
                title = {
                    Column {
                        Text(if (path == storageRoot) "ApkForge" else dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            path.removePrefix(storageRoot).ifEmpty { "/" },
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (clipboardCount > 0) {
                        IconButton(onClick = {
                            scope.launch {
                                val n = withContext(Workers.dispatcher) { paste(dir) }
                                Toast.makeText(ctx, "$n elemento(s) pegado(s)", Toast.LENGTH_SHORT).show()
                                clipboardCount = FileClipboard.files.size
                                refresh++
                            }
                        }) { Icon(Icons.Default.ContentPaste, "Pegar") }
                    }
                    IconButton(onClick = { showLeft = !showLeft }) { Icon(Icons.Default.MenuOpen, if (showLeft) "Ocultar opciones" else "Mostrar opciones") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Más") }
                        DropdownMenu(menuOpen, { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Nueva carpeta") }, onClick = { menuOpen = false; dialog = "newFolder" })
                            DropdownMenuItem(text = { Text("Nuevo archivo") }, onClick = { menuOpen = false; dialog = "newFile" })
                            DropdownMenuItem(
                                text = { Text(if (showHidden) "Ocultar archivos ocultos" else "Mostrar archivos ocultos") },
                                onClick = { menuOpen = false; showHidden = !showHidden; prefs.showHidden = showHidden },
                            )
                            DropdownMenuItem(text = { Text("Ordenar por…") }, onClick = { menuOpen = false; showSort = true })
                            DropdownMenuItem(text = { Text("Actualizar") }, onClick = { menuOpen = false; refresh++ })
                            DropdownMenuItem(text = { Text("Borrar todo aquí", color = MaterialTheme.colorScheme.error) }, onClick = { menuOpen = false; dialog = "deleteAll" })
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Ajustes") }, leadingIcon = { Icon(Icons.Default.Settings, null) },
                                onClick = { menuOpen = false; onSettings() },
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        Row(Modifier.padding(pad).fillMaxSize()) {
            // ---------------- Panel IZQUIERDO: opciones ----------------
            if (showLeft) {
                val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
                Column(
                    Modifier.width(if (wide) 230.dp else 136.dp).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                ) {
                    fun at(f: File) = path == f.absolutePath
                    SidePanelItem(Icons.Default.PhoneAndroid, "Memoria", Color(0xFF8AB4F8), path == storageRoot) { path = storageRoot }
                    SidePanelItem(Icons.Default.Download, "Descargas", Color(0xFF8AB4F8), at(Workspace.downloads)) { path = Workspace.downloads.absolutePath }
                    SidePanelItem(Icons.Default.Construction, "ApkTools", Accent, at(Workspace.root)) { Workspace.init(); path = Workspace.root.absolutePath }
                    SidePanelItem(Icons.Default.FolderSpecial, "Proyectos", Accent) { onProjects() }
                    SidePanelItem(Icons.Default.Inventory2, "Compilados", Ok, at(Workspace.builds)) { path = Workspace.builds.absolutePath }
                    SidePanelItem(Icons.Default.Unarchive, "Extraídos", AccentWarm, at(Workspace.extracted)) { path = Workspace.extracted.absolutePath }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    SidePanelItem(Icons.Default.Apps, "Apps instaladas", Ok) { onApps() }
                    SidePanelItem(Icons.Default.Search, "Buscar en archivos", Accent) { onSearch(projectRoot ?: dir) }
                    SidePanelItem(Icons.Default.TravelExplore, "Analizar", Accent) { onScan(projectRoot ?: dir) }
                    SidePanelItem(Icons.Default.AutoAwesome, "Agente IA", AccentWarm) { onAgent(projectRoot ?: dir) }
                    val studioSrc = remember(path) {
                generateSequence(dir) { it.parentFile }.take(4).firstNotNullOfOrNull { d -> ApkProject.studioSource(d)?.let { d to it } }
            }
            if (projectRoot == null && studioSrc != null) {
                val srcApk by produceState<File?>(null, studioSrc) {
                    value = withContext(Workers.dispatcher) { Workspace.findSourceApkForStudio(ctx, studioSrc.first, studioSrc.second) }
                }
                Surface(color = AccentWarm.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Esta carpeta es solo para Android Studio (PC)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("La creó una versión anterior y no se puede exportar a APK. " +
                            (if (srcApk != null) "Encontré el APK original (${srcApk!!.name}): pulsa para crear el proyecto editable y exportable."
                             else "No encontré el APK original: ábrelo de nuevo y pulsa Decompilar o Agente IA."),
                            fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                        Row {
                            srcApk?.let { src -> Button(onClick = {
                                TaskRunner.run("Creando proyecto editable", ResultKind.DIRECTORY) { log ->
                                    val existing = ApkProject.findProjectFor(src, Workspace.projects)?.dir
                                    existing ?: Workspace.newProjectDir(src).also { ApkProject.decompile(src, it, dev.apkforge.engine.DecompileOptions(), log) }
                                }
                            }) { Text("Crear proyecto editable") } }
                            Spacer(Modifier.size(8.dp))
                            TextButton(onClick = onProjects) { Text("Ir a Proyectos") }
                        }
                    }
                }
            }

            projectRoot?.let { root ->
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text("Proyecto", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp))
                        SidePanelItem(Icons.Default.Build, "Exportar nuevo APK y firmar", Ok) { buildProject(root) }
                        SidePanelItem(Icons.Default.Coffee, "Ver Java", AccentWarm) { onOpenJava(root) }
                        SidePanelItem(Icons.Default.History, "Copias de seguridad", Accent) { onBackups(root) }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    SidePanelItem(Icons.Default.Settings, "Ajustes", MaterialTheme.colorScheme.onSurfaceVariant) { onSettings() }
                }
                VerticalDivider()
            }

            // ---------------- Panel DERECHO: archivos ----------------
            Column(Modifier.weight(1f).fillMaxHeight()) {
            if (!hasAccess) {
                Surface(
                    color = AccentWarm.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = AccentWarm)
                            Spacer(Modifier.size(8.dp))
                            Text("Permiso de archivos necesario", fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "ApkForge necesita acceso a todos los archivos para abrir APKs y guardar proyectos.",
                            fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp),
                        )
                        Button(onClick = {
                            val i = Storage.allFilesAccessIntent(ctx)
                            if (i != null) ctx.startActivity(i) else permLauncher.launch(
                                arrayOf(
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                )
                            )
                        }) { Text("Conceder permiso") }
                    }
                }
            }

            var batteryOk by remember { mutableStateOf(dev.apkforge.app.core.BackgroundService.isIgnoringBattery(ctx)) }
            LaunchedEffect(refresh) { batteryOk = dev.apkforge.app.core.BackgroundService.isIgnoringBattery(ctx) }
            if (hasAccess && !batteryOk) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth()) {
                    Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Para que decompilar, compilar y la IA sigan en segundo plano, quita la optimización de batería.",
                            fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { dev.apkforge.app.core.BackgroundService.requestIgnoreBattery(ctx) }) { Text("Permitir") }
                    }
                }
            }

            projectRoot?.let { root ->
                val info = remember(root) { runCatching { ApkProject.readInfo(root) }.getOrNull() }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth(),
                ) {
                    // Nombre arriba (ancho completo) y botones debajo: así el nombre no se aplasta letra por letra en pantallas estrechas
                    Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FolderSpecial, null, tint = Accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.size(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(root.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                info?.packageName?.takeIf { it != root.name }?.let {
                                    Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            IconButton(onClick = { onAgent(root) }) { Icon(Icons.Default.AutoAwesome, "Agente IA") }
                            IconButton(onClick = { onOpenJava(root) }) { Icon(Icons.Default.Coffee, "Ver Java") }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { buildProject(root) }) {
                                Icon(Icons.Default.Build, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Exportar APK", maxLines = 1)
                            }
                        }
                    }
                }
            }

            val list = entries
            when {
                list == null -> Box(Modifier.fillMaxSize())
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Carpeta vacía", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.absolutePath }) { f ->
                        FileRow(
                            file = f,
                            onClick = {
                                when {
                                    f.isDirectory -> path = f.absolutePath
                                    f.extension.equals("apk", true) -> onOpenApk(f)
                                    isTextFile(f) -> onOpenEditor(f)
                                    else -> onOpenBinary(f)
                                }
                            },
                            onLongClick = { selected = f },
                        )
                    }
                }
            }
            }
        }
    }

    if (showSort) AlertDialog(
        onDismissRequest = { showSort = false },
        title = { Text("Ordenar por") },
        text = {
            Column {
                dev.apkforge.app.core.FileSort.modes.forEach { (id, label) ->
                    Row(Modifier.fillMaxWidth().clickable { sortMode = id; prefs.sortMode = id }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(sortMode == id, { sortMode = id; prefs.sortMode = id })
                        Text(label, fontSize = 14.sp)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(Modifier.fillMaxWidth().clickable { foldersFirst = !foldersFirst; prefs.foldersFirst = foldersFirst },
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(foldersFirst, { foldersFirst = it; prefs.foldersFirst = it })
                    Text("Carpetas primero", fontSize = 14.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = { showSort = false }) { Text("Listo") } },
    )

    // Menú contextual
    selected?.let { f ->
        if (dialog == null) {
            FileActionsDialog(
                file = f,
                onDismiss = { selected = null },
                onAction = { action ->
                    when (action) {
                        "edit" -> { selected = null; onOpenEditor(f) }
                        "binary" -> { selected = null; onOpenBinary(f) }
                        "ai" -> { selected = null; onAgent(f) }
                        "apk" -> { selected = null; onOpenApk(f) }
                        "java" -> { selected = null; onOpenJava(f) }
                        "build" -> { selected = null; buildProject(f) }
                        "sign" -> {
                            selected = null
                            val out = File(f.parentFile, f.nameWithoutExtension + "-firmado.apk")
                            TaskRunner.run("Firmando ${f.name}", ResultKind.APK) { log ->
                                ApkSigning.sign(f, out, prefs.signingConfig(), log)
                            }
                        }
                        "copy", "cut" -> {
                            FileClipboard.files = listOf(f); FileClipboard.cut = action == "cut"
                            clipboardCount = 1; selected = null
                            Toast.makeText(ctx, "Ve a otra carpeta y pulsa Pegar", Toast.LENGTH_SHORT).show()
                        }
                        "path" -> {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("ruta", f.absolutePath))
                            selected = null
                        }
                        "share" -> { selected = null; runCatching { Installer.share(ctx, f) } }
                        "rename", "delete" -> dialog = action
                    }
                },
            )
        }
    }

    when (dialog) {
        "newFolder", "newFile" -> NameDialog(
            title = if (dialog == "newFolder") "Nueva carpeta" else "Nuevo archivo", initial = "",
            onDismiss = { dialog = null },
        ) { name ->
            val target = File(dir, name)
            val ok = if (dialog == "newFolder") target.mkdirs() else runCatching { target.createNewFile() }.getOrDefault(false)
            if (!ok) Toast.makeText(ctx, "No se pudo crear", Toast.LENGTH_SHORT).show()
            dialog = null; refresh++
        }
        "rename" -> selected?.let { f ->
            NameDialog("Renombrar", f.name, onDismiss = { dialog = null; selected = null }) { name ->
                if (!f.renameTo(File(f.parentFile, name))) Toast.makeText(ctx, "No se pudo renombrar", Toast.LENGTH_SHORT).show()
                dialog = null; selected = null; refresh++
            }
        }
        "delete" -> selected?.let { f ->
            AlertDialog(
                onDismissRequest = { dialog = null; selected = null },
                title = { Text("¿Eliminar?") },
                text = { Text("Se eliminará “${f.name}”" + if (f.isDirectory) " y todo su contenido." else ".") },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Workers.dispatcher) { f.deleteRecursively() }
                            dialog = null; selected = null; refresh++
                        }
                    }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { dialog = null; selected = null }) { Text("Cancelar") } },
            )
        }
        "deleteAll" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("¿Borrar todo aquí?") },
            text = { Text("Se eliminarán TODOS los archivos de “${dir.name}” (${entries?.size ?: 0} elemento(s)) para liberar memoria. No se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    Toast.makeText(ctx, "Borrando…", Toast.LENGTH_SHORT).show()
                    scope.launch {
                        withContext(Workers.dispatcher) { dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } } }
                        Toast.makeText(ctx, "Carpeta vaciada. Memoria liberada.", Toast.LENGTH_LONG).show(); refresh++
                    }
                }) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
        )
    }
}

private fun paste(dir: File): Int {
    var n = 0
    for (src in FileClipboard.files) {
        if (!src.exists()) continue
        val dst = Workspace.unique(dir, src.nameWithoutExtension.takeIf { src.isFile } ?: src.name,
            if (src.isFile && src.extension.isNotEmpty()) ".${src.extension}" else "")
        if (FileClipboard.cut && src.renameTo(dst)) { n++; continue }
        if (src.isDirectory) src.copyRecursively(dst) else src.copyTo(dst)
        if (FileClipboard.cut) src.deleteRecursively()
        n++
    }
    if (FileClipboard.cut) FileClipboard.files = emptyList()
    return n
}

private val dateFmt = SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault())

private fun iconFor(f: File): Pair<ImageVector, Color> = when {
    f.isDirectory && ApkProject.isProject(f) -> Icons.Default.FolderSpecial to Accent
    f.isDirectory -> Icons.Default.Folder to Color(0xFF8AB4F8)
    else -> when (f.extension.lowercase()) {
        "apk", "apks", "xapk" -> Icons.Default.Android to Ok
        "smali" -> Icons.Default.Code to Color(0xFF61AFEF)
        "java", "kt" -> Icons.Default.Coffee to AccentWarm
        "xml" -> Icons.Default.Code to Color(0xFFE06C75)
        "json" -> Icons.Default.DataObject to Color(0xFFD19A66)
        "png", "jpg", "jpeg", "webp", "gif" -> Icons.Default.Image to Color(0xFFC678DD)
        "dex", "so" -> Icons.Default.Memory to Color(0xFF56B6C2)
        "txt", "md" -> Icons.Default.Description to Color(0xFFA9AFBC)
        else -> Icons.AutoMirrored.Filled.InsertDriveFile to Color(0xFFA9AFBC)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(file: File, onClick: () -> Unit, onLongClick: () -> Unit) {
    val (icon, tint) = remember(file) { iconFor(file) }
    val isProject = remember(file) { file.isDirectory && ApkProject.isProject(file) }
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.weight(1f, fill = false))
                if (isProject) { Spacer(Modifier.size(6.dp)); Pill("proyecto") }
            }
            Text(
                (if (file.isFile) file.length().humanSize() + "  ·  " else "") + dateFmt.format(Date(file.lastModified())),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FileActionsDialog(file: File, onDismiss: () -> Unit, onAction: (String) -> Unit) {
    val isApk = file.isFile && file.extension.equals("apk", true)
    val isDex = file.isFile && file.extension.equals("dex", true)
    val isProject = file.isDirectory && ApkProject.isProject(file)
    val actions = buildList {
        if (isApk) { add("apk" to "Abrir herramientas APK"); add("java" to "Ver código Java"); add("sign" to "Firmar") }
        if (isDex) add("java" to "Ver código Java")
        if (isProject) { add("build" to "Exportar nuevo APK y firmar"); add("java" to "Ver código Java") }
        if (file.isFile) add("edit" to "Abrir en el editor de texto")
        if (file.isFile) add("binary" to "Abrir como binario (hex / strings / descifrar)")
        add("ai" to "Analizar con IA")
        add("copy" to "Copiar"); add("cut" to "Cortar"); add("rename" to "Renombrar")
        add("path" to "Copiar ruta")
        if (file.isFile) add("share" to "Compartir / abrir con…")
        add("delete" to "Eliminar")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 17.sp) },
        text = {
            Column {
                actions.forEach { (id, label) ->
                    Text(
                        label,
                        color = if (id == "delete") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clickable { onAction(id) }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank() && '/' !in name, onClick = { onConfirm(name.trim()) }) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
