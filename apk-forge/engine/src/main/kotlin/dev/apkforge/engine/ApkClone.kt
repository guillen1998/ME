package dev.apkforge.engine

import com.reandroid.apk.ApkModule
import java.io.File

/**
 * Clona un APK cambiándole el nombre de paquete (applicationId), como "Clonar" de MT Manager: así se
 * puede instalar una SEGUNDA copia de la app junto a la original. Reempaqueta y firma.
 *
 * Nota: apps con FileProvider u otras "authorities" atadas al paquete viejo pueden necesitar también
 * cambiar esa authority para instalarse al lado; esta versión cambia el paquete (lo que basta en la
 * mayoría). Si el instalador se queja de un provider duplicado, hay que ajustar la authority a mano.
 */
object ApkClone {

    private val PKG = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

    fun clone(
        apk: File,
        newPackage: String,
        out: File,
        signing: SigningConfig = SigningConfig.TestKey,
        listener: ProgressListener = ProgressListener.NONE,
    ): File {
        val pkg = newPackage.trim()
        if (!PKG.matches(pkg)) throw EngineException("Nombre de paquete inválido: “$pkg”. Debe ser tipo com.ejemplo.app")
        listener.onProgress("Abriendo ${apk.name}…")
        val module = ApkModule.loadApkFile(apk)
        try {
            val manifest = module.androidManifest ?: throw EngineException("El APK no tiene AndroidManifest.")
            val old = runCatching { manifest.packageName }.getOrNull()
            if (old == pkg) throw EngineException("El paquete nuevo es igual al original; elige otro para poder instalar una copia.")
            listener.onProgress("Cambiando paquete ${old ?: "?"} → $pkg…")
            manifest.packageName = pkg
            runCatching { manifest.refresh() }
            // Quitar la firma vieja (se vuelve a firmar).
            module.zipEntryMap.removeIf {
                it.name.startsWith("META-INF/") && (it.name.endsWith(".SF") || it.name.endsWith(".RSA") ||
                    it.name.endsWith(".DSA") || it.name.endsWith(".EC") || it.name == "META-INF/MANIFEST.MF")
            }
            val unsigned = File(out.parentFile, out.nameWithoutExtension + "_unsigned.apk")
            listener.onProgress("Reempaquetando…")
            module.writeApk(unsigned)
            listener.onProgress("Firmando la copia…")
            ApkSigning.sign(unsigned, out, signing, listener)
            unsigned.delete()
            listener.onProgress("✔ Clon creado: $pkg")
            return out
        } finally {
            runCatching { module.close() }
        }
    }
}
