package dev.apkforge.app.ui.apk

import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.apkforge.app.ApkForgeApp
import dev.apkforge.app.core.Installer
import dev.apkforge.app.core.ResultKind
import dev.apkforge.app.core.TaskRunner
import dev.apkforge.app.core.Workers
import dev.apkforge.app.core.Workspace
import dev.apkforge.app.core.humanSize
import dev.apkforge.app.ui.AccentWarm
import dev.apkforge.app.ui.ActionTile
import dev.apkforge.app.ui.Danger
import dev.apkforge.app.ui.KeyValue
import dev.apkforge.app.ui.Mono
import dev.apkforge.app.ui.Ok
import dev.apkforge.app.ui.Pill
import dev.apkforge.app.ui.SectionCard
import dev.apkforge.engine.ApkInfo
import dev.apkforge.engine.ApkInspector
import dev.apkforge.engine.ApkProject
import dev.apkforge.engine.ApkSigning
import dev.apkforge.engine.DecompileOptions
import kotlinx.coroutines.withContext
import java.io.File

private data class Loaded(val info: ApkInfo?, val error: String?, val icon: Drawable?, val label: String?)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ApkInfoScreen(apk: File, onBack: () -> Unit, onOpenDir: (File) -> Unit, onOpenJava: (File) -> Unit,
                  onScan: (File) -> Unit = {}, onAgent: (File) -> Unit = {}) {
    val ctx = LocalContext.current
    val prefs = ApkForgeApp.prefs
    var showDecompile by remember { mutableStateOf(false) }
    var showStudioExport by remember { mutableStateOf(false) }
    var showClone by remember { mutableStateOf(false) }
    var diffResult by remember { mutableStateOf<String?>(null) }
    var comparing by remember { mutableStateOf(false) }
    val cmpScope = rememberCoroutineScope()
    val comparePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        comparing = true; diffResult = "Comparando…"
        cmpScope.launch {
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val tmp = File(ctx.cacheDir, "cmp_${System.currentTimeMillis()}.apk")
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    val r = dev.apkforge.engine.ApkDiff.compare(apk, tmp); tmp.delete(); r
                }.getOrElse { "No se pudo comparar: ${it.message}" }
            }
            diffResult = res; comparing = false
        }
    }

    val loaded by produceState<Loaded?>(null, apk) {
        value = withContext(Workers.dispatcher) {
            val pm = ctx.packageManager
            val pkgInfo = runCatching { pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_META_DATA) }.getOrNull()
            pkgInfo?.applicationInfo?.apply { sourceDir = apk.absolutePath; publicSourceDir = apk.absolutePath }
            val icon = runCatching { pkgInfo?.applicationInfo?.loadIcon(pm) }.getOrNull()
            val label = runCatching { pkgInfo?.applicationInfo?.loadLabel(pm)?.toString() }.getOrNull()
            try {
                Loaded(ApkInspector.inspect(apk), null, icon, label)
            } catch (t: Throwable) {
                Loaded(null, t.message ?: t.toString(), icon, label)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(apk.name, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = { IconButton(onClick = { Installer.share(ctx, apk) }) { Icon(Icons.Default.Share, "Compartir") } },
            )
        },
    ) { pad ->
        val l = loaded
        if (l == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val info = l.info
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Cabecera
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val bmp = remember(l.icon) { runCatching { l.icon?.toBitmap(144, 144)?.asImageBitmap() }.getOrNull() }
                if (bmp != null) Image(bmp, null, Modifier.size(56.dp))
                else Icon(Icons.Default.Android, null, Modifier.size(56.dp), tint = Ok)
                Spacer(Modifier.size(14.dp))
                Column {
                    Text(l.label ?: info?.appLabel ?: apk.nameWithoutExtension, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    SelectionContainer { Text(info?.packageName ?: "—", fontFamily = Mono, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(
                        "v${info?.versionName ?: "?"} (${info?.versionCode ?: "?"})  ·  ${apk.length().humanSize()}",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            l.error?.let { Text("No se pudo analizar: $it", color = Danger) }

            // Acciones
            FlowRow(
                maxItemsInEachRow = 3,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val m = Modifier.weight(1f)
                ActionTile(Icons.Default.Unarchive, "Decompilar", m) { showDecompile = true }
                ActionTile(Icons.Default.Coffee, "Ver Java", m, tint = AccentWarm) { onOpenJava(apk) }
                ActionTile(Icons.Default.Draw, "Firmar", m, tint = Ok) {
                    val out = File(Workspace.builds, apk.nameWithoutExtension + "-firmado.apk")
                    TaskRunner.run("Firmando ${apk.name}", ResultKind.APK) { log ->
                        ApkSigning.sign(apk, out, prefs.signingConfig(), log)
                    }
                }
                ActionTile(Icons.Default.InstallMobile, "Instalar", m) { Installer.install(ctx, apk) }
                ActionTile(Icons.Default.ContentCopy, "Clonar", m, tint = dev.apkforge.app.ui.Accent2) { showClone = true }
                ActionTile(Icons.Default.CompareArrows, "Comparar", m, tint = dev.apkforge.app.ui.Accent2) { runCatching { comparePicker.launch(arrayOf("*/*")) } }
                ActionTile(Icons.Default.Science, "Exportar a Android Studio (PC)", m, tint = Ok) { showStudioExport = true }
                ActionTile(Icons.Default.TravelExplore, "Analizar", m) { onScan(apk) }
                ActionTile(Icons.Default.AutoAwesome, "Agente IA", m, tint = AccentWarm) { onAgent(apk) }
            }

            if (info != null) {
                if (info.detections.isNotEmpty()) {
                    SectionCard("Detectado") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            info.detections.forEach { d ->
                                Pill(d, if (d.startsWith("Protección")) Danger else AccentWarm)
                            }
                        }
                    }
                }

                SectionCard("General") {
                    KeyValue("Paquete", info.packageName, mono = true)
                    KeyValue("Versión", "${info.versionName} (${info.versionCode})")
                    KeyValue("SDK mínimo", info.minSdk?.let { "$it  (${androidName(it)})" })
                    KeyValue("SDK objetivo", info.targetSdk?.let { "$it  (${androidName(it)})" })
                    KeyValue("Compilado con", info.compileSdk?.toString())
                    KeyValue("Application", info.applicationClass, mono = true)
                    KeyValue("Actividad principal", info.mainActivity, mono = true)
                    KeyValue("Depurable", if (info.debuggable) "Sí" else "No")
                    KeyValue("Dex", info.dexFiles.joinToString())
                    KeyValue("Archivos", info.entryCount.toString())
                    KeyValue("Ruta", apk.absolutePath, mono = true)
                }

                info.signature?.let { sig ->
                    SectionCard("Firma") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(if (sig.verified) "Válida" else "No válida", if (sig.verified) Ok else Danger)
                            if (sig.v1) Pill("v1"); if (sig.v2) Pill("v2"); if (sig.v3) Pill("v3"); if (sig.v4) Pill("v4")
                        }
                        sig.signers.forEach { s ->
                            Spacer(Modifier.size(8.dp))
                            KeyValue("Titular", s.subject)
                            KeyValue("Algoritmo", s.algorithm)
                            KeyValue("Válido hasta", s.validUntil)
                            KeyValue("SHA-256", s.sha256, mono = true)
                            KeyValue("SHA-1", s.sha1, mono = true)
                        }
                        sig.errors.take(5).forEach { Text("• $it", color = Danger, fontSize = 12.sp) }
                    }
                }

                if (info.nativeAbis.isNotEmpty()) {
                    SectionCard("Librerías nativas") {
                        info.nativeAbis.forEach { (abi, libs) ->
                            ExpandableList("$abi (${libs.size})", libs)
                        }
                    }
                }

                SectionCard("Componentes") {
                    ExpandableList("Permisos (${info.permissions.size})", info.permissions)
                    ExpandableList("Actividades (${info.activities.size})", info.activities)
                    ExpandableList("Servicios (${info.services.size})", info.services)
                    ExpandableList("Receptores (${info.receivers.size})", info.receivers)
                    ExpandableList("Proveedores (${info.providers.size})", info.providers)
                }
            }
            Spacer(Modifier.size(24.dp))
        }
    }

    if (showDecompile) {
        DecompileDialog(
            onDismiss = { showDecompile = false },
            onStart = { res, dex ->
                showDecompile = false
                val info = loaded?.info
                val base = Workspace.safeName(
                    (info?.packageName ?: apk.nameWithoutExtension) + (info?.versionName?.let { "_v$it" } ?: "")
                )
                val out = Workspace.unique(Workspace.projects, base)
                TaskRunner.run("Decompilando ${apk.name}", ResultKind.DIRECTORY) { log ->
                    ApkProject.decompile(apk, out, DecompileOptions(decodeResources = res, decodeDex = dex), log)
                    out
                }
            },
        )
    }
    if (showStudioExport) {
        fun doExport(lightweight: Boolean) {
            showStudioExport = false
            val out = Workspace.unique(Workspace.projects, Workspace.safeName((loaded?.info?.packageName ?: apk.nameWithoutExtension) + "_studio"))
            TaskRunner.run("Exportando a Android Studio" + (if (lightweight) " (ligero)" else " (completo)"), ResultKind.DIRECTORY) { log ->
                dev.apkforge.engine.ApkProject.exportStudioProject(apk, out, prefs.javaOptions(), lightweight, log)
            }
        }
        AlertDialog(
            onDismissRequest = { showStudioExport = false },
            title = { Text("Exportar a Android Studio (PC)") },
            text = { Text("Crea un proyecto Android Studio LIMPIO e independiente (app/src/main, Gradle, assets, jniLibs), para LEER y recuperar tu app en el PC.\n\n• LIGERO: tu código + librerías como dependencias de Gradle (como un proyecto normal, pesa poco).\n• COMPLETO: también el código de las librerías (pesa mucho más).\n\nOjo: el Java decompilado sirve para LEER/editar, pero puede dar errores al recompilar (es así en todos los decompiladores). Para EDITAR y REARMAR el APK sin fallos, usa “Decompilar” (proyecto smali) y luego “Exportar APK”.", fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { doExport(false) }) { Text("Completo") } },
            dismissButton = { TextButton(onClick = { doExport(true) }) { Text("Ligero (recomendado)") } },
        )
    }

    if (showClone) {
        var pkg by remember { mutableStateOf((loaded?.info?.packageName ?: "com.app") + ".clon") }
        AlertDialog(
            onDismissRequest = { showClone = false },
            title = { Text("Clonar APK") },
            text = {
                Column {
                    Text("Crea una COPIA con otro paquete para instalarla junto a la original. Se firma sola.", fontSize = 13.sp)
                    Spacer(Modifier.size(10.dp))
                    OutlinedTextField(pkg, { pkg = it.trim() }, label = { Text("Paquete nuevo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Apps con FileProvider pueden necesitar ajustar su 'authority' a mano si el instalador se queja.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showClone = false
                    val out = File(Workspace.builds, Workspace.safeName(pkg) + "-clon.apk")
                    TaskRunner.run("Clonando como $pkg", ResultKind.APK) { log ->
                        dev.apkforge.engine.ApkClone.clone(apk, pkg, out, prefs.signingConfig(), log)
                    }
                }) { Text("Clonar") }
            },
            dismissButton = { TextButton(onClick = { showClone = false }) { Text("Cancelar") } },
        )
    }

    diffResult?.let { res ->
        AlertDialog(
            onDismissRequest = { if (!comparing) diffResult = null },
            title = { Text("Comparar APK") },
            text = {
                androidx.compose.foundation.layout.Box(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(res, fontSize = 12.sp, fontFamily = dev.apkforge.app.ui.Mono) }
                }
            },
            confirmButton = { TextButton(enabled = !comparing, onClick = { diffResult = null }) { Text("Cerrar") } },
        )
    }
}

@Composable
private fun DecompileDialog(onDismiss: () -> Unit, onStart: (Boolean, Boolean) -> Unit) {
    var res by remember { mutableStateOf(true) }
    var dex by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Decompilar para EDITAR y rearmar") },
        text = {
            Column {
                Text("✅ Este proyecto SÍ se puede EDITAR y volver a armar el APK que funciona (tú o la IA). Elige qué vas a tocar — desmarcar lo que no uses lo hace MUCHO más liviano:",
                    fontSize = 12.sp, color = dev.apkforge.app.ui.Ok)
                Spacer(Modifier.size(8.dp))
                CheckRow("Recursos y manifest", "Nombre, icono, textos, colores, layouts, manifest. Ligero.", res) { res = it }
                CheckRow("Código (dex → smali)", "La lógica de la app. Pesa más (todo el código a texto).", dex) { dex = it }
                Spacer(Modifier.size(8.dp))
                Text(
                    if (!dex) "👉 Solo recursos: MUY liviano. El compilador ni toca el código — ideal para cambiar nombre, icono, textos, colores o imágenes."
                    else "Código marcado: podrás cambiar la lógica con la IA, pero el proyecto pesa más. Si solo cambias nombre/icono/textos, desmárcalo.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onStart(res, dex) }) { Text("Decompilar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun CheckRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange)
        Column {
            Text(title, fontSize = 14.sp)
            subtitle?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun ExpandableList(title: String, items: List<String>) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
    if (open) SelectionContainer {
        Column(Modifier.padding(start = 8.dp, bottom = 6.dp)) {
            items.forEach { Text(it, fontFamily = Mono, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}

private fun androidName(api: Int) = when (api) {
    in 0..20 -> "Android 4.x"; 21, 22 -> "Android 5"; 23 -> "Android 6"; 24, 25 -> "Android 7"
    26, 27 -> "Android 8"; 28 -> "Android 9"; 29 -> "Android 10"; 30 -> "Android 11"; 31, 32 -> "Android 12"
    33 -> "Android 13"; 34 -> "Android 14"; 35 -> "Android 15"; 36 -> "Android 16"; else -> "Android ${api - 20}"
}
