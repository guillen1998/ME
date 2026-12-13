package dev.apkforge.engine

import com.reandroid.apk.APKLogger
import com.reandroid.apk.ApkModule
import com.reandroid.apk.ApkModuleDecoder
import com.reandroid.apk.ApkModuleEncoder
import com.reandroid.apk.ApkModuleRawDecoder
import com.reandroid.apk.ApkModuleRawEncoder
import com.reandroid.apk.ApkModuleXmlDecoder
import com.reandroid.apk.ApkModuleXmlEncoder
import java.io.File
import java.util.Properties

data class DecompileOptions(
    /** Recursos y AndroidManifest a XML legible. Si es false quedan binarios (más rápido). */
    val decodeResources: Boolean = true,
    /** dex a smali. Si es false se copian los .dex tal cual. */
    val decodeDex: Boolean = true,
    /** Borra la carpeta de salida si ya existe. */
    val overwrite: Boolean = true,
)

data class BuildOptions(
    /** Fuerza re-ensamblar todos los dex aunque no tengan cambios. */
    val forceRebuildDex: Boolean = false,
    /** Firmar automáticamente el APK resultante. */
    val sign: Boolean = true,
    val signing: SigningConfig = SigningConfig.TestKey,
)

/** Información guardada en .apkforge/project.properties. */
data class ProjectInfo(
    val dir: File,
    val sourceApk: String?,
    val packageName: String?,
    val minSdk: Int,
    val resourcesDecoded: Boolean,
    val dexDecoded: Boolean,
)

object ApkProject {

    private const val PROPS = "$META_DIR/project.properties"

    fun decompile(
        apk: File,
        outDir: File,
        options: DecompileOptions = DecompileOptions(),
        listener: ProgressListener = ProgressListener.NONE,
    ): ProjectInfo {
        if (outDir.exists()) {
            if (!options.overwrite) throw EngineException("La carpeta ya existe: ${outDir.absolutePath}")
            listener.onProgress("Limpiando carpeta de salida…")
            outDir.deleteRecursively()
        }
        outDir.ensureDir()

        // Un intento de decompilación. [decodeRes] = decodificar recursos/manifest a XML (puede fallar
        // en APKs con resources.arsc manipulado/protegido); en ese caso se reintenta en RAW.
        fun attempt(decodeRes: Boolean): ProjectInfo {
            outDir.listFiles()?.forEach { it.deleteRecursively() }   // limpia un intento anterior fallido
            outDir.ensureDir()
            listener.onProgress("Leyendo ${apk.name}…")
            listener.onPercent(1)
            val module = ApkModule.loadApkFile(logger(listener), apk)
            listener.onPercent(4)
            try {
                val manifest = runCatching { module.androidManifest }.getOrNull()
                val minSdk = runCatching { manifest?.minSdkVersion }.getOrNull() ?: 21
                val decoder: ApkModuleDecoder = if (decodeRes) ApkModuleXmlDecoder(module) else ApkModuleRawDecoder(module)
                decoder.setApkLogger(logger(listener))
                // El mapa de IDs es solo para comentar el smali; si falla (arsc raro), seguimos sin él.
                val dexDecoder = if (options.decodeDex) BaksmaliDexDecoder(runCatching { resourceIdMap(module) }.getOrDefault(emptyMap()), listener) else null
                dexDecoder?.let { decoder.setDexDecoder(it) }
                listener.onProgress(if (decodeRes) "Decodificando recursos y manifest a XML…" else "Extrayendo archivos (recursos sin decodificar)…")
                decoder.decode(outDir)
                listener.onPercent(if (dexDecoder?.hasJobs() == true) 22 else 97)
                dexDecoder?.runAll(PercentRange(listener, 22, 98))
                val info = ProjectInfo(
                    dir = outDir, sourceApk = apk.absolutePath, packageName = runCatching { manifest?.packageName }.getOrNull(),
                    minSdk = minSdk, resourcesDecoded = decodeRes, dexDecoded = options.decodeDex,
                )
                writeInfo(info)
                listener.onPercent(100)
                listener.onProgress("✔ Decompilado en ${outDir.absolutePath}" + if (!decodeRes && options.decodeResources) " (recursos en binario: este APK tiene los recursos protegidos)" else "")
                return info
            } finally {
                runCatching { module.close() }
            }
        }

        return try {
            attempt(options.decodeResources)
        } catch (e: Throwable) {
            // Si falló decodificando TODA la tabla de recursos a XML (un .arsc protegido/corrupto rompe el
            // decodificador entero), decompila en modo seguro y LUEGO recupera los recursos legibles uno a
            // uno, saltando solo los corruptos. Así el código sale completo y la mayoría de layouts/XML también.
            if (options.decodeResources) {
                listener.onProgress("⚠ La tabla de recursos está protegida (${e.message}). Decompilo el código y recupero los recursos legibles uno por uno…")
                val info = attempt(false)
                runCatching {
                    val m = ApkModule.loadApkFile(logger(listener), apk)
                    try { upgradeResXmls(m, outDir, listener) } finally { runCatching { m.close() } }
                }
                info
            } else throw e
        }
    }

    /**
     * Recuperación TOLERANTE de recursos sobre un proyecto en modo RAW: decodifica cada XML binario de
     * recursos a XML legible y sobrescribe su archivo; los que estén corruptos/protegidos se saltan y se
     * quedan en binario. No falla nunca: lo que no se pueda, se deja como estaba.
     */
    private fun upgradeResXmls(module: ApkModule, outDir: File, listener: ProgressListener) {
        val resFiles = runCatching { module.listResFiles() }.getOrDefault(emptyList())
        if (resFiles.isEmpty()) return
        var ok = 0; var skip = 0
        for (rf in resFiles) {
            if (!runCatching { rf.isBinaryXml }.getOrDefault(false)) continue
            val done = runCatching {
                val path = rf.filePath ?: return@runCatching false
                val f = File(outDir, path)
                if (!f.isFile) return@runCatching false
                val xml = rf.readAsXmlDocument().serializeToXml()
                if (xml.isNullOrBlank()) return@runCatching false
                f.writeText(xml); true
            }.getOrDefault(false)
            if (done) ok++ else skip++
        }
        if (ok > 0 || skip > 0)
            listener.onProgress("✔ Recursos recuperados: $ok legibles" + (if (skip > 0) " · $skip protegidos (quedan en binario)" else ""))
    }

    fun isProject(dir: File) = File(dir, PROPS).isFile

    /** ¿Es una exportación para Android Studio (PC)? Devuelve el APK de origen si se conoce. */
    fun studioSource(dir: File): String? {
        if (isProject(dir) || !File(dir, "settings.gradle.kts").isFile || !File(dir, "app/src/main").isDirectory) return null
        return File(dir, "$META_DIR/studio.properties").takeIf { it.isFile }?.readLines()
            ?.firstOrNull { it.startsWith("sourceApk=") }?.substringAfter('=') ?: ""
    }

    /** Proyectos de ApkForge dentro de [projectsDir], el más reciente primero. */
    fun listProjects(projectsDir: File): List<ProjectInfo> =
        projectsDir.listFiles { f -> f.isDirectory && isProject(f) }.orEmpty()
            .mapNotNull { runCatching { readInfo(it) }.getOrNull() }
            .sortedByDescending { File(it.dir, PROPS).lastModified().coerceAtLeast(it.dir.lastModified()) }

    /** Proyecto ya decompilado de este APK (mismo archivo de origen), si existe. */
    fun findProjectFor(apk: File, projectsDir: File): ProjectInfo? =
        listProjects(projectsDir).firstOrNull { it.sourceApk == apk.absolutePath }

    fun readInfo(dir: File): ProjectInfo {
        val f = File(dir, PROPS)
        if (!f.isFile) throw EngineException("No es un proyecto de ApkForge (falta $PROPS)")
        val p = Properties().apply { f.inputStream().use { load(it) } }
        return ProjectInfo(
            dir = dir,
            sourceApk = p.getProperty("sourceApk"),
            packageName = p.getProperty("packageName"),
            minSdk = p.getProperty("minSdk")?.toIntOrNull() ?: 21,
            resourcesDecoded = p.getProperty("resourcesDecoded") != "false",
            dexDecoded = p.getProperty("dexDecoded") != "false",
        )
    }

    private fun writeInfo(info: ProjectInfo) {
        val p = Properties()
        info.sourceApk?.let { p.setProperty("sourceApk", it) }
        info.packageName?.let { p.setProperty("packageName", it) }
        p.setProperty("minSdk", info.minSdk.toString())
        p.setProperty("resourcesDecoded", info.resourcesDecoded.toString())
        p.setProperty("dexDecoded", info.dexDecoded.toString())
        val f = File(info.dir, PROPS)
        f.parentFile.ensureDir()
        f.outputStream().use { p.store(it, "ApkForge project") }
    }

    /**
     * Compila la carpeta del proyecto a un APK. Si [BuildOptions.sign] es true, el resultado
     * queda firmado (v1+v2+v3) y alineado, listo para instalar.
     */
    fun build(
        projectDir: File,
        outApk: File,
        options: BuildOptions = BuildOptions(),
        listener: ProgressListener = ProgressListener.NONE,
    ): File {
        val info = readInfo(projectDir)
        val encoder: ApkModuleEncoder = if (info.resourcesDecoded) ApkModuleXmlEncoder() else ApkModuleRawEncoder()
        encoder.setApkLogger(logger(listener))
        encoder.setDexEncoder(
            SmaliDexEncoder(maxOf(info.minSdk, 15), options.forceRebuildDex, listener, PercentRange(listener, 20, 82))
        )

        listener.onPercent(2)
        // Recursos nuevos (colores, textos, layouts, @+id…) necesitan ID: se registran solos.
        if (info.resourcesDecoded) runCatching { ResourceIds.registerNew(projectDir, listener) }
            .onFailure { listener.onProgress("⚠ No se pudieron registrar recursos nuevos: ${it.message}") }
        listener.onProgress(if (info.resourcesDecoded) "Compilando recursos y manifest…" else "Empaquetando archivos…")
        encoder.scanDirectory(projectDir)
        listener.onPercent(84)
        val module = encoder.apkModule
        outApk.absoluteFile.parentFile.ensureDir()
        val unsigned = if (options.sign) File(outApk.absolutePath + ".unsigned.tmp") else outApk
        try {
            listener.onProgress("Escribiendo APK…")
            module.writeApk(unsigned)
            listener.onPercent(if (options.sign) 90 else 100)
        } finally {
            runCatching { module.close() }
        }
        if (options.sign) {
            try {
                ApkSigning.sign(unsigned, outApk, options.signing, listener)
            } finally {
                unsigned.delete()
            }
        }
        // Informe de cambios junto al APK, para saber qué entró en esta versión.
        runCatching {
            val pending = ChangeLog.sinceLastExport(projectDir).size
            val all = ChangeLog.all(projectDir)
            File(outApk.parentFile, outApk.nameWithoutExtension + "_cambios.txt").writeText(ChangeLog.report(projectDir, all))
            ChangeLog.markExported(projectDir)
            listener.onProgress(if (all.isEmpty()) "⚠ Sin cambios registrados: el APK es igual al original (solo re-firmado)"
                else "Incluye ${all.size} cambio(s) (${pending} nuevo(s) desde la última exportación) · informe: ${outApk.nameWithoutExtension}_cambios.txt")
        }
        listener.onPercent(100)
        listener.onProgress("✔ APK generado: ${outApk.absolutePath} (${outApk.length() / 1024} KB)")
        return outApk
    }

    /**
     * Reconstruye un proyecto de Android Studio ABRIBLE Y COMPILABLE combinando lo mejor de cada
     * herramienta: código Java con jadx y recursos+manifest limpios con ARSCLib (sin aapt, sin AWT).
     * Genera build.gradle.kts, settings.gradle.kts y gradle.properties.
     *
     * Aviso honesto: ninguna herramienta garantiza compilar a la primera una app de release
     * (R, librerías sin fuente, ofuscación). Es un punto de partida real, no magia.
     */
    private fun cleanManifest(text: String) = text
        .replace(Regex("\\s+package=\"[^\"]*\""), "")                       // AGP 8: el package va en namespace del build.gradle
        .replace(Regex("\\s+platformBuildVersion(?:Code|Name)=\"[^\"]*\""), "")
        .replace(Regex("\\s+compileSdkVersion(?:Codename)?=\"[^\"]*\""), "")

    /**
     * Exporta un proyecto Android Studio LIMPIO e INDEPENDIENTE (nivel raíz, estructura app/src/main),
     * como un proyecto normal — NO el proyecto smali al lado. Pensado para recuperar TU app cuando no
     * tienes el código fuente (p. ej. hecha con un creador web). Incluye recursos a XML, AndroidManifest,
     * assets (las páginas web: assets/www, index.html…), librerías nativas (.so) en jniLibs, y el código
     * en Java. Por defecto LIGERO: las librerías (AndroidX, Google, Kotlin…) NO se decompilan, van como
     * dependencias de Gradle igual que un proyecto de verdad → pesa como uno normal, no 200 MB.
     */
    fun exportStudioProject(
        apk: File,
        outDir: File,
        javaOptions: JavaDecompilerOptions = JavaDecompilerOptions(),
        lightweight: Boolean = true,
        listener: ProgressListener = ProgressListener.NONE,
    ): File {
        outDir.ensureDir()
        val mainDir = File(outDir, "app/src/main").apply { ensureDir() }
        val info = runCatching { ApkInspector.inspect(apk, verifySignature = false) }.getOrNull()
        var pkg = info?.packageName

        // 1) Recursos + manifest + assets + librerías nativas: se extraen a un temporal (sin smali, rápido).
        listener.onProgress("Extrayendo recursos, manifest y assets…")
        val tmp = File(outDir, ".recover-tmp").apply { deleteRecursively(); ensureDir() }
        runCatching { decompile(apk, tmp, DecompileOptions(decodeResources = true, decodeDex = false, overwrite = true), listener) }
            .onFailure { listener.onProgress("⚠ Recursos: ${it.message}") }
        // Manifest (a app/src/main)
        tmp.walkTopDown().firstOrNull { it.isFile && it.name == "AndroidManifest.xml" }?.let { mf ->
            val text = runCatching { mf.readText() }.getOrDefault("")
            Regex("package=\"([^\"]+)\"").find(text)?.groupValues?.get(1)?.let { p -> if (pkg == null) pkg = p }
            if (text.isNotBlank()) File(mainDir, "AndroidManifest.xml").writeText(cleanManifest(text))
        }
        // Recursos -> app/src/main/res
        tmp.resolve("resources").listFiles()?.sortedBy { it.name }
            ?.firstNotNullOfOrNull { File(it, "res").takeIf { r -> r.isDirectory } }?.let { resSrc ->
                val resDst = File(mainDir, "res"); resSrc.copyRecursively(resDst, overwrite = true); File(resDst, "values/public.xml").delete()
            }
        // Assets (las páginas web de la app: assets/www, index.html…) -> app/src/main/assets
        tmp.walkTopDown().firstOrNull { it.isDirectory && it.name == "assets" && (it.listFiles()?.isNotEmpty() == true) }
            ?.let { it.copyRecursively(File(mainDir, "assets"), overwrite = true) }
        // Librerías nativas (.so) -> app/src/main/jniLibs/<abi>/
        tmp.walkTopDown().firstOrNull { it.isDirectory && it.name == "lib" && it.walkTopDown().any { f -> f.extension == "so" } }
            ?.let { it.copyRecursively(File(mainDir, "jniLibs"), overwrite = true) }
        tmp.deleteRecursively()

        // 2) Código a Java con jadx (LIGERO por defecto: librerías como dependencias de Gradle).
        listener.onProgress(if (lightweight) "Decompilando tu código a Java (librerías como dependencias)…" else "Decompilando TODO el código a Java…")
        val jadxRes = File(outDir, ".jadx-res")
        runCatching {
            JavaDecompiler.open(apk, javaOptions.copy(excludeLibraries = lightweight), listener).use { it.exportSourcesTo(File(mainDir, "java"), jadxRes, listener) }
        }.onFailure { listener.onProgress("⚠ Java: ${it.message}") }
        jadxRes.deleteRecursively()

        // 3) Scripts de Gradle en la RAÍZ: queda como un proyecto Android Studio normal, listo para abrir.
        writeGradleFiles(outDir, pkg ?: "com.decompiled.app", info?.minSdk ?: 21, info?.targetSdk ?: 34,
            info?.versionCode ?: 1, info?.versionName ?: "1.0")
        listener.onProgress("✔ Proyecto Android Studio LIMPIO en ${outDir.absolutePath}: ábrelo directo en Android Studio.")
        return outDir
    }

    private fun writeGradleFiles(outDir: File, pkg: String, min: Int, target: Int, vCode: Int, vName: String) {
        File(outDir, "settings.gradle.kts").writeText(
            """
            pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
            dependencyResolutionManagement { repositories { google(); mavenCentral() } }
            rootProject.name = "${pkg.substringAfterLast('.')}"
            include(":app")
            """.trimIndent()
        )
        File(outDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application") version "8.7.3" apply false
                id("org.jetbrains.kotlin.android") version "2.0.21" apply false
            }
            """.trimIndent()
        )
        File(outDir, "gradle.properties").writeText(
            "org.gradle.jvmargs=-Xmx2g\nandroid.useAndroidX=true\nandroid.nonFinalResIds=false\n"
        )
        File(outDir, "gradle/wrapper").ensureDir()
        File(outDir, "gradle/wrapper/gradle-wrapper.properties").writeText(
            "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.11.1-bin.zip\n"
        )
        File(outDir, "app/build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
            }
            android {
                namespace = "$pkg"
                compileSdk = ${maxOf(target, 34)}
                defaultConfig {
                    applicationId = "$pkg"
                    minSdk = $min
                    targetSdk = $target
                    versionCode = $vCode
                    versionName = "$vName"
                }
                buildTypes { release { isMinifyEnabled = false } }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
            }
            dependencies {
                // Librerías comunes (NO se decompilaron: van como dependencias, como un proyecto normal).
                // jadx no puede saber las versiones EXACTAS que usaba la app: ajústalas si algo no resuelve.
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("androidx.appcompat:appcompat:1.7.0")
                implementation("androidx.constraintlayout:constraintlayout:2.1.4")
                implementation("androidx.recyclerview:recyclerview:1.3.2")
                implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
                implementation("com.google.android.material:material:1.12.0")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                implementation("com.squareup.retrofit2:retrofit:2.11.0")
                implementation("com.squareup.retrofit2:converter-gson:2.11.0")
                implementation("com.google.code.gson:gson:2.11.0")
                implementation("com.github.bumptech.glide:glide:4.16.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
                // Si la app usa Firebase, ExoPlayer/Media3, Play Services, etc., añádelos aquí.
            }
            """.trimIndent()
        )
        File(outDir, "LEEME.txt").writeText(
            """
            Proyecto reconstruido por ApkForge (código: jadx · recursos: ARSCLib).

            Cómo abrirlo:
              1. Ábrelo en Android Studio (File > Open).
              2. Deja que sincronice Gradle.
              3. Añade en app/build.gradle.kts las dependencias que falten (AndroidX, Material,
                 Retrofit, etc.) según los imports que aparezcan sin resolver.

            Por qué puede no compilar a la primera (le pasa a CUALQUIER decompilador):
              - Las librerías externas vienen como código decompilado; conviene borrar esos
                paquetes y añadirlos como dependencias de Gradle.
              - Si la app estaba ofuscada, los nombres no se pueden recuperar.
              - Algunos recursos con IDs fijos pueden necesitar ajustes.
            """.trimIndent()
        )
    }

    /** ID de recurso -> "tipo/nombre", para comentar las constantes en el smali. */
    private fun resourceIdMap(module: ApkModule): Map<Int, String> {
        val table = runCatching { module.tableBlock }.getOrNull() ?: return emptyMap()
        val map = HashMap<Int, String>()
        runCatching {
            for (pkg in table.listPackages()) {
                val it = pkg.resources
                while (it.hasNext()) {
                    val e = it.next()
                    val type = e.type ?: continue
                    val name = e.name ?: continue
                    map[e.resourceId] = "$type/$name"
                }
            }
        }
        return map
    }

    internal fun logger(listener: ProgressListener) = object : APKLogger {
        override fun logMessage(msg: String) = listener.onProgress(msg)
        override fun logError(msg: String, tr: Throwable?) =
            listener.onProgress("⚠ $msg" + (tr?.message?.let { ": $it" } ?: ""))
        override fun logVerbose(msg: String) {}
    }
}
