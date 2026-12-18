package dev.apkforge.engine

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Compara DOS APK (como "Comparar" de MT Manager): qué archivos se añadieron, se quitaron o cambiaron,
 * más las diferencias de paquete/versión. Solo lectura, no modifica nada.
 */
object ApkDiff {

    private fun entries(apk: File): Map<String, String> {
        val out = HashMap<String, String>()
        ZipFile(apk).use { z ->
            val md = MessageDigest.getInstance("SHA-256")
            for (e in z.entries()) {
                if (e.isDirectory) continue
                md.reset()
                z.getInputStream(e).use { ins ->
                    val buf = ByteArray(64 * 1024); var n = ins.read(buf)
                    while (n >= 0) { md.update(buf, 0, n); n = ins.read(buf) }
                }
                out[e.name] = md.digest().joinToString("") { "%02x".format(it) }.take(16) + ":" + e.size
            }
        }
        return out
    }

    fun compare(a: File, b: File): String {
        val ea = runCatching { entries(a) }.getOrElse { return "No se pudo leer ${a.name}: ${it.message}" }
        val eb = runCatching { entries(b) }.getOrElse { return "No se pudo leer ${b.name}: ${it.message}" }
        val ia = runCatching { ApkInspector.inspect(a, verifySignature = false) }.getOrNull()
        val ib = runCatching { ApkInspector.inspect(b, verifySignature = false) }.getOrNull()

        val added = (eb.keys - ea.keys).sorted()
        val removed = (ea.keys - eb.keys).sorted()
        val changed = ea.keys.intersect(eb.keys).filter { ea[it] != eb[it] }.sorted()

        fun size(f: File) = f.length().let { if (it >= 1_048_576) "%.1f MB".format(it / 1_048_576.0) else "${it / 1024} KB" }
        fun diff(name: String, x: String?, y: String?) = if (x == y) "" else "\n  $name: ${x ?: "—"}  →  ${y ?: "—"}"

        return buildString {
            appendLine("COMPARAR APK")
            appendLine("A: ${a.name} (${size(a)})")
            appendLine("B: ${b.name} (${size(b)})")
            appendLine()
            appendLine("App:" +
                diff("paquete", ia?.packageName, ib?.packageName) +
                diff("versión", ia?.versionName, ib?.versionName) +
                diff("versionCode", ia?.versionCode?.toString(), ib?.versionCode?.toString()) +
                diff("minSdk", ia?.minSdk?.toString(), ib?.minSdk?.toString()) +
                diff("targetSdk", ia?.targetSdk?.toString(), ib?.targetSdk?.toString()))
            appendLine()
            appendLine("Archivos: +${added.size} añadidos · -${removed.size} quitados · ~${changed.size} cambiados")
            fun section(title: String, list: List<String>) {
                if (list.isEmpty()) return
                appendLine(); appendLine("$title (${list.size}):")
                list.take(120).forEach { appendLine("  $it") }
                if (list.size > 120) appendLine("  … y ${list.size - 120} más")
            }
            section("➕ Añadidos", added)
            section("➖ Quitados", removed)
            section("✏ Cambiados", changed)
        }
    }
}
