package app.lumiere.android

import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * What the app draws before its first frame must be a real picture. The launcher's icon is XML from Android 8 on, which neither
 * a <bitmap> nor painterResource can draw: the app crashed at every start, and a crashed app can't update itself.
 */
class StartupResourcesTest {
    /** A picture read by the Java the tests run on; Android's own library, which they compile against, has no reader. */
    private class Picture(private val image: Any) {
        private fun ask(name: String) = image.javaClass.getMethod(name).invoke(image) as Int
        private val rgb = image.javaClass.getMethod("getRGB", Int::class.java, Int::class.java)
        val width = ask("getWidth"); val height = ask("getHeight")
        fun colour(x: Int, y: Int) = rgb.invoke(image, x, y) as Int
    }
    private fun picture(file: File) = Picture(Class.forName("javax.imageio.ImageIO").getMethod("read", File::class.java).invoke(null, file)!!)

    private val main = File("src/main").takeIf { it.exists() } ?: File("app/src/main")

    @Test fun launchWindowUsesARealPicture() {
        val boot = File(main, "res/drawable/boot.xml").readText()
        Regex("""android:src="@(\w+)/(\w+)"""").findAll(boot).forEach { m ->
            val (folder, name) = m.destructured
            assertTrue("boot.xml draws @$folder/$name, which must be a picture, not a mipmap", folder == "drawable")
            val png = main.resolve("res").listFiles().orEmpty().filter { it.name.startsWith("drawable") }
                .any { File(it, "$name.png").exists() || File(it, "$name.webp").exists() }
            assertTrue("boot.xml draws @drawable/$name, which has no PNG", png)
        }
    }

    /** regression: artwork filling the whole layer was shown half as large again, its edges cut away. */
    @Test fun `regression - the launcher shows the Mac's own picture whole`() {
        val icon = File(main, "res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertTrue("nothing is drawn over the picture", "<foreground android:drawable=\"@android:color/transparent\"" in icon)
        val art = picture(File(main, "../../../../Lumiere/Resources/AppIcon.png").takeIf { it.exists() } ?: return)
        val layer = picture(File(main, "res/mipmap-xxxhdpi/ic_launcher_background.png"))
        // The middle 72 of 108 is what a launcher shows.
        val shown = layer.width * 72 / 108
        val edge = (layer.width - shown) / 2
        fun light(p: Int) = (p shr 16 and 255) + (p shr 8 and 255) + (p and 255)
        var apart = 0L; var looked = 0
        for (x in 4 until shown - 4 step 4) for (y in 4 until shown - 4 step 4) {
            apart += abs(light(layer.colour(edge + x, edge + y)) - light(art.colour(x * art.width / shown, y * art.height / shown))); looked++
        }
        assertTrue("the picture is not where a launcher looks: ${apart / looked}", apart / looked < 24)
    }

    /** From Android 12 the launch screen is the system's: left alone it shows the launcher icon cut to a circle. */
    @Test fun `regression - the launch screen shows the icon whole`() {
        val theme = File(main, "res/values-v31/themes.xml").readText()
        assertTrue("@drawable/splash_icon" in theme && "windowSplashScreenBackground\">@color/canvas" in theme)
        val inset = Regex("inset=\"(\\d+)%\"").find(File(main, "res/drawable/splash_icon.xml").readText())!!.groupValues[1].toInt() / 100.0
        // Half its side, out to a corner rounded as the Mac's is, against the circle's own third of the width.
        val side = 1 - 2 * inset
        val corner = 220.0 / 1024
        assertTrue("its corners are cut", side * ((0.5 - corner) * sqrt(2.0) + corner) < 1 / 3.0)
    }

    @Test fun noScreenPaintsTheLauncherIcon() {
        main.resolve("java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            if (Regex("""painterResource\([^)]*R\.mipmap\.""").containsMatchIn(f.readText()))
                fail("${f.name} paints a mipmap; the launcher icon is XML on Android 8+ and crashes painterResource")
        }
    }
}
