package dev.apkforge.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class FeatureInjectorTest {
    private val sample: File? = System.getProperty("apkforge.sampleApk")?.let(::File)?.takeIf { it.isFile }

    @Test
    fun injectsBrowserAndPlayerThatAssemble() {
        if (sample == null) { println("sin sampleApk, salto"); return }
        val proj = File(System.getProperty("java.io.tmpdir"), "feat-proj-${System.currentTimeMillis()}")
        ApkProject.decompile(sample!!, proj, DecompileOptions())

        // Navegador con su propio ícono
        val r1 = FeatureInjector.inject(proj, FeatureInjector.Feature.BROWSER, "https://ejemplo.com", ownLauncher = true)
        println("BROWSER -> $r1")
        assertTrue(r1.startsWith("✔"), "navegador no se inyectó: $r1")

        // Reproductor sin ícono propio
        val r2 = FeatureInjector.inject(proj, FeatureInjector.Feature.PLAYER, "https://ejemplo.com/v.mp4", ownLauncher = false)
        println("PLAYER -> $r2")
        assertTrue(r2.startsWith("✔"), "reproductor no se inyectó: $r2")

        // Terminal con su propio ícono
        val r3 = FeatureInjector.inject(proj, FeatureInjector.Feature.TERMINAL, "", ownLauncher = true)
        println("TERMINAL -> $r3")
        assertTrue(r3.startsWith("✔"), "terminal no se inyectó: $r3")
        val term = proj.walkTopDown().first { it.name == "TerminalActivity.smali" }
        assertTrue(CodeAssistant.validateSmali(term.readText()) == null, "TerminalActivity no ensambla")

        // Las clases inyectadas deben existir y ENSAMBLAR
        val browser = proj.walkTopDown().first { it.name == "BrowserActivity.smali" }
        val player = proj.walkTopDown().first { it.name == "PlayerActivity.smali" }
        assertTrue(CodeAssistant.validateSmali(browser.readText()) == null, "BrowserActivity no ensambla")
        assertTrue(CodeAssistant.validateSmali(player.readText()) == null, "PlayerActivity no ensambla")
        assertTrue(browser.readText().contains("https://ejemplo.com"), "URL del navegador no aplicada")

        // Manifest: registradas + permiso de internet + launcher solo para el navegador
        val manifest = File(proj, "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("dev.apkforge.feature.BrowserActivity"), "navegador no en el manifest")
        assertTrue(manifest.contains("dev.apkforge.feature.PlayerActivity"), "reproductor no en el manifest")
        assertTrue(manifest.contains("android.permission.INTERNET"), "falta permiso INTERNET")
        val browserBlock = manifest.substringAfter("BrowserActivity").substringBefore("</activity>")
        assertTrue(browserBlock.contains("LAUNCHER"), "el navegador debería tener su propio ícono")

        proj.deleteRecursively()
    }
}
