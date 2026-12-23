package app.lumiere.android

import java.io.File
import org.junit.Assert.assertTrue

/** The app's own sources, for the tests that check wiring no device is needed for. Tests run from the module or from the project. */
object Sources {
    private val root: File = listOf("src", "app/src").map(::File).first { File(it, "main/AndroidManifest.xml").exists() }

    fun file(path: String): File = File(root, path)
    fun main(path: String): String = file("main/java/app/lumiere/android/$path").readText()
    fun quest(name: String): String = file("quest/java/app/lumiere/android/spatial/$name").readText()

    /** Every Kotlin source under [folder] ("main", "quest"). */
    fun kotlin(folder: String): List<File> = file("$folder/java").walkTopDown().filter { it.extension == "kt" }.sortedBy { it.path }.toList()

    /** [fn]'s body in [text]: from its declaration to the next function at the class's own indent. */
    fun body(text: String, fn: String): String {
        val start = text.indexOf(fn)
        check(start >= 0) { "no $fn" }
        val ends = listOf("\n    fun ", "\n    private fun ", "\n    override fun ", "\n    internal fun ").map { text.indexOf(it, start + fn.length) }.filter { it >= 0 }
        return text.substring(start, ends.minOrNull() ?: text.length)
    }
}

/** The source at [path] says each of [words]. */
internal fun holds(path: String, vararg words: String) = words.forEach { assertTrue("$path no longer has: $it", Sources.main(path).contains(it)) }
