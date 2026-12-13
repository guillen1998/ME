package dev.apkforge.app.ui.agent

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.apkforge.app.ApkForgeApp
import dev.apkforge.app.core.AgentMsg
import dev.apkforge.app.core.AgentStore
import dev.apkforge.app.core.AiFactory
import dev.apkforge.app.core.JavaSessions
import dev.apkforge.app.ui.Accent
import dev.apkforge.app.ui.AccentWarm
import dev.apkforge.app.ui.Danger
import dev.apkforge.app.ui.Mono
import dev.apkforge.app.ui.Ok
import dev.apkforge.engine.AgentConfig
import dev.apkforge.engine.AgentPreset
import dev.apkforge.engine.AiProvider
import dev.apkforge.engine.ForgeAgent
import dev.apkforge.engine.JavaDecompiler
import dev.apkforge.engine.OpenAiCompatAgent
import java.io.File
import kotlinx.coroutines.launch

/**
 * Chat con el agente de IA. La conversación vive en AgentStore: si sales de la pantalla (o de la
 * app) el agente sigue trabajando y la notificación muestra qué está haciendo.
 */
/**
 * Entrada al agente. Si le pasas un APK, la IA no trabaja sobre el APK suelto: usa (o crea
 * decompilándolo) su proyecto en ApkTools/Proyectos, para que lo que edite se pueda exportar.
 */
@Composable
fun AgentScreen(target: File, onBack: () -> Unit, onOpenSettings: () -> Unit,
                initialPreset: AgentPreset? = null, initialPrompt: String? = null, onOpenDir: (File) -> Unit = {},
                onSwitch: (File) -> Unit = {}, onBackups: (File) -> Unit = {}) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Carpeta dentro de un proyecto -> la raíz del proyecto. Carpeta antigua de Android Studio -> su APK original.
    val resolved = remember(target) {
        when {
            target.isDirectory && dev.apkforge.engine.ApkProject.isProject(target) -> target
            target.isDirectory -> generateSequence(target) { it.parentFile }.firstOrNull { dev.apkforge.engine.ApkProject.isProject(it) }
                ?: dev.apkforge.engine.ApkProject.studioSource(target)?.let { m -> dev.apkforge.app.core.Workspace.findSourceApkForStudio(ctx, target, m) }
                ?: target
            else -> target
        }
    }
    if (resolved != target) { AgentScreen(resolved, onBack, onOpenSettings, initialPreset, initialPrompt, onOpenDir, onSwitch, onBackups); return }
    val isApk = target.isFile && target.extension.equals("apk", true)
    if (!isApk) { AgentChat(target, onBack, onOpenSettings, initialPreset, initialPrompt, onOpenDir, onSwitch, onBackups); return }

    var project by remember(target) {
        mutableStateOf(dev.apkforge.engine.ApkProject.findProjectFor(target, dev.apkforge.app.core.Workspace.projects)?.dir)
    }
    val task by dev.apkforge.app.core.TaskRunner.state.collectAsState()
    LaunchedEffect(target) {
        if (project == null && !dev.apkforge.app.core.TaskRunner.isBusy) {
            dev.apkforge.app.core.TaskRunner.run("Preparando el proyecto para la IA", dev.apkforge.app.core.ResultKind.NONE) { log ->
                val out = dev.apkforge.app.core.Workspace.newProjectDir(target)
                dev.apkforge.engine.ApkProject.decompile(target, out, dev.apkforge.engine.DecompileOptions(), log)
                out
            }
        }
    }
    LaunchedEffect(task?.running, task?.error) {
        val t = task
        if (project == null && t != null && !t.running && t.error == null) {
            project = dev.apkforge.engine.ApkProject.findProjectFor(target, dev.apkforge.app.core.Workspace.projects)?.dir
            if (project != null) dev.apkforge.app.core.TaskRunner.dismiss()
        }
    }
    val p = project
    if (p != null) AgentChat(p, onBack, onOpenSettings, initialPreset, initialPrompt, onOpenDir, onSwitch, onBackups)
    else Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.size(80.dp))
        CircularProgressIndicator()
        Spacer(Modifier.size(16.dp))
        Text("Decompilando ${target.name} en ApkTools/Proyectos para que la IA pueda editarlo y luego exportarlo…",
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        task?.error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentChat(target: File, onBack: () -> Unit, onOpenSettings: () -> Unit,
                      initialPreset: AgentPreset?, initialPrompt: String?, onOpenDir: (File) -> Unit,
                      onSwitch: (File) -> Unit = {}, onBackups: (File) -> Unit = {}) {
    val prefs = ApkForgeApp.prefs
    var preset by rememberSaveable {
        mutableStateOf(initialPreset ?: AgentStore.lastPreset(target)
            ?: if (target.isFile && !target.extension.equals("apk", true)) AgentPreset.FILE_ANALYST else AgentPreset.EXPLAIN)
    }
    var input by remember { mutableStateOf("") }
    var showExport by remember { mutableStateOf(false) }
    var exportDir by remember { mutableStateOf<File?>(null) }
    var showSide by rememberSaveable { mutableStateOf(true) }
    if (showExport || exportDir != null) {
        val dir = exportDir ?: target
        val info = remember(dir) { runCatching { dev.apkforge.engine.ApkProject.readInfo(dir) }.getOrNull() }
        dev.apkforge.app.ui.ExportApkDialog(
            defaultName = dev.apkforge.app.core.Workspace.exportName(info?.packageName ?: dir.name),
            detail = "Compila “${dir.name}” con los cambios (tuyos y de la IA) y lo firma, listo para instalar y probar.",
            onDismiss = { showExport = false; exportDir = null },
            project = dir,
        ) { out ->
            dev.apkforge.app.core.TaskRunner.run("Exportando ${out.name}", dev.apkforge.app.core.ResultKind.APK, project = dir) { log ->
                prefs.exportProject(dir, out, log)
            }
        }
    }
    var resetCounter by remember { mutableIntStateOf(0) }
    var showHistory by remember { mutableStateOf(false) }
    var showPresets by remember { mutableStateOf(false) }
    var exportAsked by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var soloLabel by remember { mutableStateOf(prefs.soloModelLabel) }
    var confirmClearMem by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var deleteProjectTarget by remember { mutableStateOf<File?>(null) }
    var projectsGen by remember { mutableIntStateOf(0) }   // fuerza refrescar el panel al borrar
    val ctxToast = androidx.compose.ui.platform.LocalContext.current
    val editToolNames = remember { setOf("write_file", "replace_lines", "insert_lines", "replace_in_file", "replace_all", "list_to_grid", "hex_patch", "delete_file", "move_file", "import_file", "rename_symbol", "decrypt_recipe") }
    val listState = rememberLazyListState()
    val ready = prefs.aiReady()
    val provider = prefs.aiProvider
    val key = run { soloLabel; dev.apkforge.app.core.AgentLauncher.key(target, preset, resetCounter) }

    val session = remember(key, ready) {
        AgentStore.session(key, preset.title) { s ->
            dev.apkforge.app.core.AgentLauncher.create(target, preset, s, prefs.agentAllowEdits)
        }
    }
    val messages = session.messages
    val running by session.running
    val tokens by session.tokens

    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    LaunchedEffect(running) { if (running) exportAsked = false }   // nueva tarea -> volver a ofrecer exportar al terminar
    // "Analizar con IA" desde un archivo: arranca solo.
    LaunchedEffect(session) {
        if (initialPrompt != null && messages.isEmpty() && session.agent != null && !running)
            session.send(initialPrompt, emptyList(), if (dev.apkforge.engine.ApkProject.isProject(target)) target else null)
    }

    // Imágenes para mostrarle a la IA (capturas de la app, iconos nuevos, fotos…)
    val pendingImages = remember { androidx.compose.runtime.mutableStateListOf<ByteArray>() }
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(4)
    ) { uris -> uris.forEach { u -> loadImage(appCtx, u)?.let { pendingImages += it } } }
    // Archivos (de cualquier tipo) para que la app los analice y se los dé a la IA
    val pendingFiles = remember { androidx.compose.runtime.mutableStateListOf<dev.apkforge.engine.FileAnalyst.Attachment>() }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> uris.take(5).forEach { u -> loadFile(appCtx, u)?.let { if (pendingFiles.none { f -> f.name == it.name }) pendingFiles += it } } }
    val isProject = dev.apkforge.engine.ApkProject.isProject(target)

    if (showHistory) ChatHistoryDialog(AgentStore.chatFile(key), running, onDismiss = { showHistory = false }) { chat ->
        showHistory = false
        session.persist()
        AgentStore.chatFile(key)?.let { f -> runCatching { dev.apkforge.app.core.AgentSession.saver.submit { dev.apkforge.engine.ChatHistory.archive(f) }.get(3, java.util.concurrent.TimeUnit.SECONDS) } }
        session.loadChat(chat); session.persist()
    }

    if (showModelPicker) ModelPickerDialog(
        endpoints = remember(soloLabel, provider) { runCatching { prefs.builtinEndpoints() }.getOrDefault(emptyList()) },
        current = soloLabel,
        onDismiss = { showModelPicker = false },
        onPick = { label -> prefs.soloModelLabel = label; soloLabel = label; showModelPicker = false })

    fun toast(m: String) = android.widget.Toast.makeText(ctxToast, m, android.widget.Toast.LENGTH_LONG).show()
    if (confirmClearMem) ConfirmDialog("Limpiar memoria del proyecto",
        "Borra las notas que las IAs guardaron sobre este proyecto (puntos clave). No toca tus archivos ni los cambios. Útil si la memoria quedó con ideas viejas (p. ej. de un cierre que ya no aplica).",
        "Limpiar", onDismiss = { confirmClearMem = false }) {
        confirmClearMem = false
        runCatching { File(target, ".apkforge/memory.md").delete() }
        toast("Memoria del proyecto limpiada.")
    }
    if (confirmRestore) ConfirmDialog("Restaurar proyecto a original",
        "Devuelve TODOS los archivos del proyecto a como estaban recién decompilado (deshace todos los cambios, tuyos y de la IA). Tienes copias de seguridad. Luego empieza una conversación nueva.",
        "Restaurar", danger = true, onDismiss = { confirmRestore = false }) {
        confirmRestore = false
        dev.apkforge.app.core.AppScope.scope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { dev.apkforge.engine.ProjectHistory.restoreOriginal(target) } }
            val msg = r.fold({ if (it != null) "Proyecto restaurado a original. Empieza una conversación nueva." else "No había copia original que restaurar." }, { "No se pudo restaurar: ${it.message}" })
            android.os.Handler(android.os.Looper.getMainLooper()).post { toast(msg) }
        }
    }
    if (confirmDeleteAll) ConfirmDialog("Borrar TODOS los proyectos",
        "Elimina del móvil todas las decompilaciones de ApkTools/Proyectos. No se puede deshacer. (No borra los APK originales de tu galería ni los exportados.)",
        "Borrar todo", danger = true, onDismiss = { confirmDeleteAll = false }) {
        confirmDeleteAll = false
        toast("Borrando todos los proyectos…")
        // En segundo plano: borrar árboles enormes en el hilo principal cerraba la app.
        dev.apkforge.app.core.AppScope.scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { dev.apkforge.app.core.Workspace.projects.listFiles()?.forEach { it.deleteRecursively() } } }
            android.os.Handler(android.os.Looper.getMainLooper()).post { toast("Todos los proyectos borrados.") }
        }
        onBack()
    }
    deleteProjectTarget?.let { dir ->
        ConfirmDialog("Borrar proyecto", "Elimina “${dir.name}” del móvil. No se puede deshacer.", "Borrar", danger = true,
            onDismiss = { deleteProjectTarget = null }) {
            val wasCurrent = dir.absolutePath == target.absolutePath
            deleteProjectTarget = null
            toast("Borrando “${dir.name}”…")
            // En segundo plano: borrar un proyecto grande en el hilo principal cerraba la app.
            dev.apkforge.app.core.AppScope.scope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
                android.os.Handler(android.os.Looper.getMainLooper()).post { toast("Proyecto borrado."); projectsGen++ }
            }
            if (wasCurrent) onBack()
        }
    }

    fun send() {
        val text = input.trim().ifEmpty {
            if (pendingImages.isNotEmpty()) "Analiza esta imagen." else if (pendingFiles.isNotEmpty()) "Analiza este archivo y dime qué es y qué contiene." else defaultPrompt(preset) }
        input = ""
        session.send(text, pendingImages.toList(), if (isProject) target else null, attachments = pendingFiles.toList())
        pendingImages.clear(); pendingFiles.clear()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Agente IA", fontSize = 17.sp)
                            Spacer(Modifier.size(6.dp))
                            Text(preset.title, fontSize = 11.sp, color = Accent, fontWeight = FontWeight.SemiBold)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showModelPicker = true }) {
                            Text((if (soloLabel.isNotBlank()) "Individual: $soloLabel" else dev.apkforge.app.core.AiFactory.label(prefs)) + "  ·  " + target.name,
                                fontSize = 11.sp, color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Default.KeyboardArrowDown, "Elegir IA", Modifier.size(16.dp), tint = Accent)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = {
                    // Mostrar/ocultar el panel lateral de proyectos de un toque
                    IconButton(onClick = { showSide = !showSide }) {
                        Icon(Icons.Default.ViewSidebar, if (showSide) "Ocultar proyectos" else "Ver proyectos",
                            tint = if (showSide) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Menú de 3 rayas: modo del agente, proyecto, historial
                    Box {
                        IconButton(onClick = { showPresets = true }) { Icon(Icons.Default.Menu, "Menú") }
                        androidx.compose.material3.DropdownMenu(showPresets, onDismissRequest = { showPresets = false }) {
                            if (dev.apkforge.engine.ApkProject.isProject(target)) {
                                Text("Proyecto", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Abrir archivos del proyecto") }, onClick = { showPresets = false; onOpenDir(target) })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Copias de seguridad") }, onClick = { showPresets = false; onBackups(target) })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Exportar APK") }, onClick = { showPresets = false; showExport = true })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Restaurar proyecto a original") }, onClick = { showPresets = false; confirmRestore = true })
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Limpiar memoria del proyecto") }, onClick = { showPresets = false; confirmClearMem = true })
                                androidx.compose.material3.HorizontalDivider()
                            }
                            Text("Modo del agente", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            AgentPreset.entries.forEach { pr ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(pr.title + if (pr == preset) "  ✓" else "", fontWeight = if (pr == preset) FontWeight.Bold else FontWeight.Normal) },
                                    onClick = { if (!running) preset = pr; showPresets = false })
                            }
                            androidx.compose.material3.HorizontalDivider()
                            androidx.compose.material3.DropdownMenuItem(text = { Text("Historial de conversaciones") }, onClick = { showPresets = false; showHistory = true })
                            if (messages.isNotEmpty() && !running)
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Nueva conversación") }, onClick = { showPresets = false; AgentStore.drop(key); resetCounter++ })
                        }
                    }
                },
            )
        },
    ) { pad ->
        Row(Modifier.padding(pad).fillMaxSize().imePadding()) {
        if (showSide) {
            ProjectsSidePanel(current = target, onSwitch = onSwitch, onExport = { exportDir = it },
                onOpen = onOpenDir, onBackups = onBackups, onDelete = { deleteProjectTarget = it },
                onDeleteAll = { confirmDeleteAll = true }, refreshKey = projectsGen)
            androidx.compose.material3.VerticalDivider()
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (session.needsResume.value && !running) {
                Surface(color = AccentWarm.copy(alpha = 0.16f), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (session.interrupted.value) "⚠ La app se cerró mientras la IA trabajaba" else "📜 Conversación recuperada",
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Del " + java.text.SimpleDateFormat("dd/MM/yy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(session.restoredAt)) +
                            ". Pulsa reanudar y la IA recibe todo lo hablado y los cambios hechos, y sigue donde quedó.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.Button(onClick = { session.resume(if (isProject) target else null) },
                            enabled = session.agent != null, modifier = Modifier.padding(top = 6.dp).fillMaxWidth()) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Reanudar sesión")
                        }
                    }
                }
            }

            if (!ready) {
                Surface(color = AccentWarm.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(12.dp).fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Configura un proveedor de IA", fontWeight = FontWeight.SemiBold)
                        Text("En Ajustes elige Claude o un modelo abierto gratis: OpenRouter, Groq u Ollama (en tu PC, sin clave).",
                            fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                        AssistChip(onClick = onOpenSettings, label = { Text("Abrir Ajustes") })
                    }
                }
            } else if (messages.isEmpty()) {
                Column(Modifier.padding(16.dp)) {
                    Text(preset.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Sigue trabajando aunque salgas: verás el progreso en la notificación.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    if (prefs.agentAllowEdits) Text("Edición ACTIVADA: puede cambiar archivos (con copia de seguridad).",
                        fontSize = 12.sp, color = AccentWarm, modifier = Modifier.padding(top = 6.dp))
                }
            }

            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages.toList()) { m -> MessageBubble(m) }
                if (running) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp)); Text(session.status.value ?: "La IA trabaja…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (tokens.isNotEmpty()) Text(tokens, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp))

            // Ventana de contexto: cuánta memoria de la charla se está usando antes de que se resuma sola.
            if (messages.isNotEmpty()) {
                val chars = messages.sumOf { m -> when (m) {
                    is AgentMsg.User -> m.text.length
                    is AgentMsg.Assistant -> m.text.length
                    is AgentMsg.Tool -> (m.result?.length ?: 0) + m.summary.length + m.tool.length
                    is AgentMsg.Info -> m.text.length
                } }
                val pct = (chars / 220_000f).coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Contexto ${(pct * 100).toInt()}%", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(8.dp))
                    androidx.compose.material3.LinearProgressIndicator(progress = { pct }, modifier = Modifier.weight(1f).height(4.dp),
                        color = if (pct > 0.85f) AccentWarm else Accent)
                    if (pct > 0.85f) { Spacer(Modifier.size(6.dp)); Text("se resume solo", fontSize = 10.sp, color = AccentWarm) }
                }
            }

            // Al terminar una edición: ofrecer exportar el APK (si dices No, igual puedes desde el menú ☰).
            if (isProject && !running && !exportAsked && messages.any { it is AgentMsg.Tool && it.tool in editToolNames }) {
                Surface(color = Ok.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("✅ Cambios finalizados. ¿Exportar APK?", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { exportAsked = true }) { Text("No") }
                        androidx.compose.material3.Button(onClick = { exportAsked = true; showExport = true }) { Text("Sí, exportar") }
                    }
                }
            }

            if (isProject && !running) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickTasks.forEach { (label, prompt) ->
                    androidx.compose.material3.SuggestionChip(onClick = { input = prompt }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            if (pendingImages.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pendingImages.forEachIndexed { i, img ->
                    androidx.compose.foundation.layout.Box {
                        Thumb(img, 64)
                        androidx.compose.material3.SmallFloatingActionButton(onClick = { pendingImages.removeAt(i) },
                            modifier = Modifier.size(22.dp).align(Alignment.TopEnd)) { Text("×", fontSize = 12.sp) }
                    }
                }
            }
            if (pendingFiles.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pendingFiles.forEachIndexed { i, f ->
                    AssistChip(onClick = { pendingFiles.removeAt(i) },
                        leadingIcon = { Icon(Icons.Default.InsertDriveFile, null, Modifier.size(16.dp)) },
                        label = { Text(f.name + "  ×", fontSize = 12.sp, maxLines = 1) })
                }
            }
            Row(Modifier.padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = {
                    picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = ready && !running) { Icon(Icons.Default.AddPhotoAlternate, "Adjuntar imagen", tint = AccentWarm) }
                IconButton(onClick = { runCatching { filePicker.launch(arrayOf("*/*")) } },
                    enabled = ready && !running) { Icon(Icons.Default.AttachFile, "Adjuntar archivo", tint = Accent) }
                OutlinedTextField(input, { input = it }, modifier = Modifier.weight(1f), enabled = ready, maxLines = 4,
                    placeholder = { Text(if (preset == AgentPreset.CHAT) "Pregunta algo…" else "Escribe o pulsa enviar para empezar") })
                Spacer(Modifier.size(6.dp))
                if (running) IconButton(onClick = { session.stop() }) { Icon(Icons.Default.Stop, "Parar", tint = Danger) }
                else IconButton(onClick = { send() }, enabled = ready) { Icon(Icons.AutoMirrored.Filled.Send, "Enviar", tint = Accent) }
            }
        }
        }
    }
}

/**
 * Panel lateral del agente: el proyecto que edita la IA ahora y tus otros proyectos
 * (decompilaciones), cada uno con botón para exportarlo firmado. Tocar uno cambia la IA a ese proyecto.
 */
@Composable
private fun ProjectsSidePanel(current: File, onSwitch: (File) -> Unit, onExport: (File) -> Unit,
                             onOpen: (File) -> Unit, onBackups: (File) -> Unit,
                             onDelete: (File) -> Unit, onDeleteAll: () -> Unit, refreshKey: Int) {
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val projects by androidx.compose.runtime.produceState<List<dev.apkforge.engine.ProjectInfo>>(emptyList(), current, refreshKey) {
        value = kotlinx.coroutines.withContext(dev.apkforge.app.core.Workers.dispatcher) {
            runCatching { dev.apkforge.engine.ApkProject.listProjects(dev.apkforge.app.core.Workspace.projects) }.getOrDefault(emptyList())
        }
    }
    val active = AgentStore.activeTargets()
    val isProj = dev.apkforge.engine.ApkProject.isProject(current)
    LazyColumn(
        Modifier.width(if (wide) 240.dp else 168.dp).fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 6.dp),
    ) {
        item {
            Text("Editando", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            SideProject(current.name, isCurrent = true, working = active[current.absolutePath] == true,
                exportable = isProj, onClick = {}, onExport = { onExport(current) }, onDelete = { onDelete(current) })
            // Acciones del proyecto que edita la IA: abrir sus archivos, ver copias, exportar.
            if (isProj) Row(Modifier.padding(start = 14.dp, end = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                androidx.compose.material3.TextButton(onClick = { onOpen(current) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Abrir", fontSize = 11.sp) }
                androidx.compose.material3.TextButton(onClick = { onBackups(current) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Copias", fontSize = 11.sp) }
            }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Proyectos", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
        items(projects.filter { it.dir.absolutePath != current.absolutePath }, key = { it.dir.absolutePath }) { p ->
            SideProject(p.dir.name, isCurrent = false, working = active[p.dir.absolutePath] == true, exportable = true,
                onClick = { onSwitch(p.dir) }, onExport = { onExport(p.dir) }, onDelete = { onDelete(p.dir) })
        }
        if (projects.size <= 1) item {
            Text("Decompila otros APK y aparecerán aquí.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
        }
        if (projects.size > 1) item {
            androidx.compose.material3.TextButton(onClick = onDeleteAll, modifier = Modifier.padding(start = 6.dp, top = 4.dp)) {
                Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp), tint = Danger); Spacer(Modifier.size(4.dp))
                Text("Borrar todos", fontSize = 11.sp, color = Danger)
            }
        }
    }
}

@Composable
private fun SideProject(name: String, isCurrent: Boolean, working: Boolean, exportable: Boolean, onClick: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FolderSpecial, null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(name, fontSize = 12.sp, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.DeleteSweep, "Borrar proyecto", Modifier.size(16.dp), tint = Danger) }
        }
        if (working) Text("IA trabajando…", fontSize = 10.sp, color = AccentWarm, modifier = Modifier.padding(start = 24.dp))
        if (exportable) androidx.compose.material3.TextButton(onClick = onExport, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.padding(start = 16.dp)) {
            Icon(Icons.Default.Save, null, Modifier.size(14.dp), tint = Ok); Spacer(Modifier.size(4.dp)); Text("Exportar APK", fontSize = 11.sp, color = Ok)
        }
    }
}

/** Diálogo de confirmación reutilizable (acción peligrosa = botón en rojo). */
@Composable
private fun ConfirmDialog(title: String, message: String, confirm: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message, fontSize = 13.sp) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) Danger else Accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private fun defaultPrompt(p: AgentPreset) = when (p) {
    AgentPreset.EXPLAIN -> "Explícame qué hace esta app."
    AgentPreset.NETWORK -> "Haz el mapa de red: servidores, endpoints y qué clase llama a cada uno."
    AgentPreset.DEOBFUSCATE -> "Propón nombres reales para las clases ofuscadas más importantes."
    AgentPreset.SECURITY -> "Haz una auditoría de seguridad de esta app."
    AgentPreset.MODDER -> "Dime qué puedo modificar y espera mis instrucciones."
    AgentPreset.FILE_ANALYST -> "Analiza este archivo: qué es, qué contiene y si está cifrado, descífralo."
    AgentPreset.CHAT -> "Hola, ¿qué puedes hacer con esta app?"
}

private fun fmtTime(at: Long): String = if (at <= 0L) "" else java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at))

/** Botón pequeño para copiar un texto al portapapeles (con aviso). */
@Composable
private fun CopyButton(text: String, label: String = "Copiar") {
    val clip = LocalClipboardManager.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.TextButton(
        onClick = { clip.setText(AnnotatedString(text)); android.widget.Toast.makeText(ctx, "Copiado", android.widget.Toast.LENGTH_SHORT).show() },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
    ) {
        Icon(Icons.Default.ContentCopy, null, Modifier.size(14.dp)); Spacer(Modifier.size(4.dp)); Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun MessageBubble(m: AgentMsg) {
    when (m) {
        is AgentMsg.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(0.85f)) {
                Column(Modifier.padding(12.dp)) {
                    if (m.files.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp).horizontalScroll(rememberScrollState())) {
                        m.files.take(6).forEach { AssistChip(onClick = {}, leadingIcon = { Icon(Icons.Default.InsertDriveFile, null, Modifier.size(14.dp)) }, label = { Text(it, fontSize = 11.sp, maxLines = 1) }) }
                    }
                    if (m.images.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                        m.images.take(4).forEach { Thumb(it, 72) }
                    }
                    SelectionContainer { Text(m.text, fontSize = 14.sp) }
                    Text(fmtTime(m.at), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.End).padding(top = 2.dp))
}
            }
        }
        is AgentMsg.Assistant -> Column(Modifier.fillMaxWidth()) {
            SelectionContainer { Text(m.text, fontSize = 14.sp, lineHeight = 20.sp) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(fmtTime(m.at), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                Spacer(Modifier.weight(1f)); CopyButton(m.text)
            }
        }
        // Tarjeta de herramienta PLEGADA: ves de un vistazo qué hace y en qué archivo; al tocar se
        // abre y muestra TODO lo que tocó (el contenido/diff) para revisar si editó algo mal. Copiable.
        is AgentMsg.Tool -> {
            var open by remember(m) { mutableStateOf(false) }
            val canOpen = !m.result.isNullOrBlank()
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().then(if (canOpen) Modifier.clickable { open = !open } else Modifier)) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Build, null, Modifier.size(14.dp), tint = if (m.error) Danger else Ok)
                        Spacer(Modifier.size(6.dp))
                        Text(m.tool, fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (m.summary.isNotBlank()) { Spacer(Modifier.size(6.dp)); Text(m.summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                        if (canOpen) { Spacer(Modifier.weight(1f)); Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, if (open) "Ocultar" else "Ver detalle", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (open && canOpen) {
                        Spacer(Modifier.size(6.dp))
                        SelectionContainer {
                            Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                                Text(m.result!!, fontFamily = Mono, fontSize = 11.sp,
                                    color = if (m.error) Danger else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { CopyButton(m.result!!) }
                    }
                }
            }
        }
        is AgentMsg.Info -> Text(m.text, fontSize = 12.sp, color = if (m.error) Danger else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** Tareas guiadas: la app prepara la instrucción; tú completas el detalle. */
private val quickTasks = listOf(
    "¿Cómo funciona la app?" to "Explícame cómo funciona esta app por dentro: su arquitectura, las pantallas principales, qué clases las manejan y el flujo general. Usa project_map, find_classes y java_class.",
    "¿Dónde está…?" to "¿En qué parte del código/recursos está y cómo funciona: ",
    "¿Cómo se conecta?" to "Averigua cómo se conecta la app a internet: servidores, URLs/endpoints, API keys o tokens, y qué clase hace cada petición. Usa scan_findings, search_text y class_xref, y haz un mapa claro.",
    "¿Qué URLs tiene?" to "Lista TODAS las URLs, dominios, IPs y endpoints que usa la app (incluye los de dentro de dex y .so). Usa scan_findings y search_text. Dime cuál es el servidor principal y qué clase la usa.",
    "Extraer algo" to "Extrae y muéstrame (descifrando si hace falta) lo siguiente del APK: ",
    "➕ Agregar navegador web" to "Agrega una función de navegador web interno (WebView) con su propio ícono. Usa add_feature con type=navegador. URL: ",
    "➕ Agregar reproductor" to "Agrega una función de reproductor de video (VideoView) con su propio ícono. Usa add_feature con type=reproductor. URL del video/stream: ",
    "➕ Agregar terminal" to "Agrega una función de terminal/consola de comandos con su propio ícono. Usa add_feature con type=terminal.",
    "Cambiar nombre de la app" to "Cambia el nombre visible de la app a \"\"",
    "Cambiar icono" to "Cambia el icono de la app por la imagen que adjunto (impórtala y úsala en todos los mipmap).",
    "Traducir al español" to "Traduce al español todos los textos visibles de la app que estén en otro idioma (strings.xml base).",
    "Cambiar colores" to "Cambia los colores principales del tema a: ",
    "Explicar esta pantalla" to "Te adjunto una captura: dime qué layout y qué clases forman esta pantalla y cómo se podría cambiar.",
    "Cambiar un texto" to "Cambia el texto \"\" por \"\" en toda la app.",
    "Cambiar diseño de lista" to "En la pantalla de la captura, haz que los elementos de la lista se muestren en cuadrícula de 3 columnas.",
    "¿Por qué mi mod se rompe?" to "Modifiqué la app y ahora falla (no carga datos, no inicia sesión o se cierra). Usa check_integrity para ver si hay comprobación de firma u otra protección contra modificación, y dime con claridad si tiene arreglo o no.",
    "Buscar en internet" to "Busca en internet (web_search) información sobre: ",
    "La app se cierra al abrir" to "Exporté la app tras tus cambios y al abrirla se cierra sola. Usa read_crash para leer el error; si no hay log, usa add_crash_catcher, revisa list_changes y los archivos que editaste, encuentra qué lo rompió y arréglalo.",
)

/** Lee una imagen elegida y la reduce (máx. 1280 px, JPEG) para enviarla rápido. */
/** Lee un archivo subido (máx. 20 MB) para que la app lo analice y se lo prepare a la IA. */
private fun loadFile(ctx: android.content.Context, uri: android.net.Uri): dev.apkforge.engine.FileAnalyst.Attachment? = runCatching {
    val name = runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "archivo"
    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readNBytes(48 * 1024 * 1024) }
    dev.apkforge.engine.FileAnalyst.Attachment(name, bytes)
}.getOrNull()

private fun loadImage(ctx: android.content.Context, uri: android.net.Uri): ByteArray? = runCatching {
    val raw = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching raw
    val scale = minOf(1f, 1280f / maxOf(bmp.width, bmp.height))
    val out = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    java.io.ByteArrayOutputStream().also { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}.getOrNull()

@Composable
private fun Thumb(bytes: ByteArray, sizeDp: Int) {
    val bmp = remember(bytes) { runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull() }
    if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(sizeDp.dp).androidx_clip(),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}

private fun Modifier.androidx_clip() = this.then(Modifier.clip(RoundedCornerShape(8.dp)))


/**
 * Selector de IA desde la cabecera: "Equipo" (todas trabajan y turnan cuando una se agota) o
 * "Individual" (eliges UNA y solo esa trabaja). Lista todos los modelos disponibles.
 */
@Composable
private fun ModelPickerDialog(endpoints: List<dev.apkforge.engine.AiEndpoint>, current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Cómo quieres que trabaje la IA?") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().clickable { onPick("") }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(current.isBlank(), { onPick("") })
                    Column(Modifier.padding(start = 4.dp)) {
                        Text("Equipo (recomendado)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Todas trabajan juntas; cuando una agota su límite, sigue la siguiente sola.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("O trabajar con UNA sola IA (individual):", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
                if (endpoints.isEmpty()) Text("No hay modelos disponibles. Añade una clave en Ajustes.", fontSize = 12.sp, color = AccentWarm)
                endpoints.forEach { ep ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(ep.label) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(current == ep.label, { onPick(ep.label) })
                        Text(ep.label, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}


/** Conversaciones anteriores de esta carpeta y perfil (la más reciente arriba). Abrir una la recupera para reanudarla. */
@Composable
private fun ChatHistoryDialog(current: File?, running: Boolean, onDismiss: () -> Unit, onOpen: (dev.apkforge.engine.ChatHistory.Chat) -> Unit) {
    val list = remember(current) { current?.let { dev.apkforge.engine.ChatHistory.archives(it) }.orEmpty() }
    val fmt = remember { java.text.SimpleDateFormat("dd/MM/yy HH:mm", java.util.Locale.getDefault()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Historial de conversaciones") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (list.isEmpty()) Text("No hay conversaciones anteriores. Al pulsar “Nueva conversación”, la actual se guarda aquí.", fontSize = 13.sp)
                list.forEach { (f, c) ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(fmt.format(java.util.Date(c.updated)) + " · ${c.messages.size} mensajes", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(c.messages.firstOrNull { it.kind == "user" }?.text?.take(90) ?: "", fontSize = 11.sp, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.TextButton(enabled = !running, onClick = { f.delete(); onOpen(c) }) { Text("Abrir") }
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
