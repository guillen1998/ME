package dev.apkforge.engine

import java.io.File

/**
 * Inyecta FUNCIONES/pantallas NUEVAS en un proyecto decompilado: una Activity autocontenida que usa
 * SOLO el framework de Android (sin librerías que empaquetar) — un navegador web (WebView) o un
 * reproductor (VideoView). El smali de las plantillas se generó compilando Java real (javac → d8 →
 * baksmali), así que ensambla y funciona. Se registra en el AndroidManifest y, opcional, con su propio
 * ícono en el launcher (lo más seguro: la función nueva no depende de tocar el código existente).
 */
object FeatureInjector {

    enum class Feature(val className: String, val resName: String, val label: String, val defaultUrl: String, val needsInternet: Boolean) {
        BROWSER("BrowserActivity", "BrowserActivity.smali", "Navegador web (WebView)", "https://www.google.com", true),
        PLAYER("PlayerActivity", "PlayerActivity.smali", "Reproductor (VideoView)", "https://example.com/video.mp4", true),
        TERMINAL("TerminalActivity", "TerminalActivity.smali", "Terminal (consola de comandos)", "", false),
    }

    fun featureOf(type: String): Feature? {
        val t = type.lowercase()
        return when {
            t.contains("naveg") || t.contains("web") || t.contains("browser") -> Feature.BROWSER
            t.contains("repro") || t.contains("video") || t.contains("player") || t.contains("reproduc") -> Feature.PLAYER
            t.contains("termin") || t.contains("consola") || t.contains("shell") || t.contains("comando") -> Feature.TERMINAL
            else -> null
        }
    }

    private fun template(feature: Feature): String =
        FeatureInjector::class.java.getResourceAsStream("/dev/apkforge/engine/features/${feature.resName}")
            ?.bufferedReader()?.use { it.readText() }
            ?: throw EngineException("No se encontró la plantilla ${feature.resName}")

    /** Inyecta la función en el proyecto. Devuelve un resumen legible. */
    fun inject(project: File, feature: Feature, url: String, ownLauncher: Boolean): String {
        if (!ApkProject.isProject(project)) throw EngineException("No es un proyecto decompilado.")
        val smali = template(feature).replace("__URL__", url.replace("\"", ""))
        // 1) Validar que ensambla ANTES de tocar nada.
        CodeAssistant.validateSmali(smali)?.let { return "No se pudo añadir la función: el código no ensambla ($it)." }

        // 2) Escribir la Activity en una carpeta de smali del proyecto.
        val smaliRoot = File(project, "smali")
        val classesDir = smaliRoot.listFiles { f -> f.isDirectory && f.name.startsWith("classes") }?.minByOrNull { it.name }
            ?: File(smaliRoot, "classes").apply { mkdirs() }
        val outDir = File(classesDir, "dev/apkforge/feature").apply { mkdirs() }
        val classFile = File(outDir, "${feature.className}.smali")
        classFile.writeText(smali)
        ChangeLog.record(classFile, null, smali, "IA", "add_feature ${feature.name}")

        // 3) Registrar en el AndroidManifest (solo si está en XML legible).
        val fqcn = "dev.apkforge.feature.${feature.className}"
        val manifest = File(project, "AndroidManifest.xml")
        var manifestNote = "⚠ No encontré el AndroidManifest en XML; regístrala a mano."
        if (manifest.isFile) {
            val before = manifest.readText()
            if (before.contains("<manifest")) {
                var m = before
                if (!m.contains(fqcn)) {
                    val launcher = if (ownLauncher)
                        "<intent-filter><action android:name=\"android.intent.action.MAIN\"/>" +
                        "<category android:name=\"android.intent.category.LAUNCHER\"/>" +
                        "<category android:name=\"android.intent.category.LEANBACK_LAUNCHER\"/></intent-filter>"
                    else ""
                    val label = if (feature == Feature.BROWSER) "Navegador" else "Reproductor"
                    val activity = "<activity android:name=\"$fqcn\" android:exported=\"true\" " +
                        "android:label=\"$label\" android:configChanges=\"orientation|screenSize|keyboardHidden\">$launcher</activity>"
                    m = if (m.contains("</application>")) m.replaceFirst("</application>", "    $activity\n</application>")
                        else return "Función escrita, pero el manifest no tiene </application>; regístrala a mano: $fqcn"
                }
                if (feature.needsInternet && !m.contains("android.permission.INTERNET")) {
                    m = m.replaceFirst("<application", "<uses-permission android:name=\"android.permission.INTERNET\"/>\n    <application")
                }
                if (m != before) { manifest.writeText(m); ChangeLog.record(manifest, before, m, "IA", "add_feature manifest") }
                manifestNote = "registrada en el manifest" + (if (ownLauncher) " con su propio ícono/acceso" else "")
            }
        }
        return "✔ Función «${feature.label}» añadida: clase $fqcn, $manifestNote. URL: $url.\n" +
            "Exporta el APK para probarla" + (if (ownLauncher) " (aparecerá como un acceso/ícono nuevo)." else "; lánzala desde un botón o acceso de la app.")
    }
}
