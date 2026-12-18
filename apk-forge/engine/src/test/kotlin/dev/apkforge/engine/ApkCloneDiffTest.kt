package dev.apkforge.engine
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class ApkCloneDiffTest {
    private val sample: File? = System.getProperty("apkforge.sampleApk")?.let(::File)?.takeIf { it.isFile }
    @Test fun cloneAndDiff() {
        if (sample == null) { println("sin sampleApk, salto"); return }
        val out = File(System.getProperty("apkforge.cloneOut") ?: (System.getProperty("java.io.tmpdir") + "/clone.apk"))
        ApkClone.clone(sample!!, "dev.apkforge.clone.test", out, SigningConfig.TestKey)
        assertTrue(out.isFile && out.length() > 0, "clon no se creó")
        println("CLON: ${out.absolutePath} (${out.length()} bytes)")
        val diff = ApkDiff.compare(sample!!, out)
        println("=== DIFF ===\n" + diff.take(600))
        assertTrue(diff.contains("paquete"), "diff sin sección paquete")
    }
}
