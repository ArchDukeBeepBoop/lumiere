package app.lumiere.android.spatial

import app.lumiere.android.Sources
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The library in the app that reads a hand's fingers, built by hand from fingers.c. */
class FingersTest {
    private val source = Sources.file("quest/native/fingers.c")
    private val library = Sources.file("quest/jniLibs/arm64-v8a/libfingers.so")
    private fun File.sha256() = MessageDigest.getInstance("SHA-256").digest(readBytes()).joinToString("") { "%02x".format(it) }
    private val text = String(library.readBytes(), Charsets.ISO_8859_1)

    @Test fun `the library is the one built from the source beside it`() =
        assertTrue("changed since: run Scripts/fingers.sh", text.contains("fingers.c ${source.sha256()}"))

    @Test fun `it answers to the names the app calls it by`() {
        val kotlin = Sources.quest("Fingers.kt")
        for (f in Regex("private external fun (\\w+)").findAll(kotlin).map { it.groupValues[1] }.toList().also { assertEquals(2, it.size) })
            assertTrue(f, text.contains("Java_app_lumiere_android_spatial_Fingers_$f\u0000"))
        // The shrinker keeps a class with native functions under its own name (proguard-android-optimize.txt).
        assertTrue(Sources.file("../build.gradle.kts").readText().contains("getDefaultProguardFile(\"proguard-android-optimize.txt\")"))
    }

    @Test fun `it is for the headset, in pages of 16 KB, and needs no other library`() {
        val b = ByteBuffer.wrap(library.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("64-bit", 2, b.get(4).toInt())
        assertEquals("ARM", 183, b.getShort(18).toInt())
        val at = b.getLong(32).toInt(); val size = b.getShort(54).toInt()
        val parts = (0 until b.getShort(56).toInt()).map { at + it * size }
        val loads = parts.filter { b.getInt(it) == 1 }
        assertTrue(loads.isNotEmpty())
        loads.forEach { assertEquals(16_384L, b.getLong(it + 48)) }
        val dynamic = parts.first { b.getInt(it) == 2 }
        val from = b.getLong(dynamic + 8).toInt()
        val tags = (0 until (b.getLong(dynamic + 32) / 16).toInt()).map { b.getLong(from + it * 16) }
        assertFalse("DT_NEEDED", 1L in tags)
    }

    // A fault in native code can't be caught: without the mark, the theater would stop every time it opened.
    @Test fun `a version that stops as it first asks for the fingers doesn't ask again`() {
        val begin = Sources.quest("Fingers.kt").substringAfter("private fun begin(").substringBefore("companion object")
        val marks = begin.indexOf("putInt(ASKING, BuildConfig.VERSION_CODE).commit()")
        assertTrue("written down before it asks", marks in 0 until begin.indexOf("System.loadLibrary("))
        assertTrue("and taken back after it has answered and read once", begin.indexOf("remove(ASKING)") > begin.indexOf("read(0, "))
        assertTrue(begin.indexOf("getInt(ASKING, 0) == BuildConfig.VERSION_CODE") in 0 until marks)
    }
}
