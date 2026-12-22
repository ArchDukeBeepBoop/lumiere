package app.lumiere.android.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The landscapes drawn for both eyes (2026-12-20): the deck at your feet a metre or two off, the film's
 * screen at the place's distance, the water, land or clouds as far off as the sky. A screen over the deck
 * would hide what your eyes see nearer than it, a clash no flat picture had and no screenshot shows.
 */
class LandscapeTest {
    private val landscapes = Place.entries.filter { it.group == Place.Group.LANDSCAPES }

    /** Every shape a film comes in: a phone's, square, 4:3, 16:9 and scope. */
    private val shapes = listOf(1080 to 1920, 1080 to 1080, 1440 to 1080, 1920 to 1080, 1920 to 804)

    // Flat, a landscape read as far off, so its screen stood six times the place's distance off and as many times
    // larger (FAR). As a pair the deck is a metre or two off and the screen belongs at the place's own distance.
    @Test fun `regression - a landscape's screen stands at its own distance among its pair's depths, not six times off`() {
        for (p in landscapes) for (eyes in floatArrayOf(0.058f, Place.PICTURE_EYES_M, 0.071f)) {
            val k = eyes / Place.PICTURE_EYES_M
            val s = p.screen(1920, 1080, 2, eyes)
            assertEquals("${p.name}, eyes ${eyes * 1000} mm apart", p.distanceM * k, s.distanceM, 1e-3f)
            assertEquals(p.name, TheaterGeometry.span(TheaterGeometry.SIZE_DEGREES[2], p.distanceM) * k, s.widthM, 1e-2f)
            assertEquals(p.name, p.aboveEyesM * k, s.aboveEyesM, 1e-3f)
        }
    }

    // A phone's video stood 117° tall at the largest size, down over the deck; in your room it stops at 62°.
    @Test fun `regression - a tall film's screen outside your room is no taller than your view comfortably takes`() {
        for (p in Place.entries.filter { it.drawn == null && !it.passthrough })
            for (size in TheaterGeometry.SIZE_DEGREES.indices) for ((w, h) in shapes) {
                val s = p.screen(w, h, size)
                val tall = Math.toDegrees(2.0 * atan(s.heightM / 2.0 / s.distanceM))
                assertTrue("${p.name} ${w}x$h at size $size: ${"%.1f".format(tall)}° tall", tall <= TheaterGeometry.MAX_TALL_DEGREES + 0.01)
            }
    }

    // The screen stands in front of the pair, so where it covers the deck it hides what your eyes see nearer than it.
    @Test fun `regression - in every landscape nothing the screen covers is nearer than it, whatever the film, size or seat`() {
        for (p in landscapes) {
            val eyes = Eyes(drawableFile(p.picture!!))
            val near = (-50..50 step 10).associateWith { eyes.near(it.toDouble()) }
            assertTrue("${p.name}: the deck straight ahead, below you", near.getValue(0).any { it < -20 })
            for (size in TheaterGeometry.SIZE_DEGREES.indices) for (seat in TheaterGeometry.SEAT_NAMES.indices) for ((w, h) in shapes) {
                // As the stage stands it (TheaterStage): the place's screen, moved by your seat.
                val s = TheaterGeometry.seated(p.screen(w, h, size), seat)
                for ((azimuth, seen) in near) {
                    val across = s.distanceM * tan(Math.toRadians(azimuth.toDouble()))
                    if (abs(across) > s.widthM / 2) continue
                    val far = sqrt(s.distanceM * s.distanceM + across * across)
                    val foot = Math.toDegrees(atan((s.aboveEyesM - s.heightM / 2) / far))
                    val head = Math.toDegrees(atan((s.aboveEyesM + s.heightM / 2) / far))
                    val under = seen.filter { it > foot - CLEAR_DEGREES && it < head + CLEAR_DEGREES }
                    assertTrue("${p.name} ${w}x$h size $size seat $seat, ${azimuth}°: the screen, ${"%.1f".format(foot)}° to " +
                        "${"%.1f".format(head)}°, covers something nearer at ${under.joinToString { "%.1f°".format(it) }}", under.isEmpty())
                }
            }
        }
    }

    /**
     * A landscape's pair, the left eye's picture above the right's (Place.stereo), as brightness over the band
     * the screen can cover: [SPAN] either side of straight ahead, from [TOP] above the horizon to [BOTTOM] below.
     */
    private class Eyes(file: java.io.File) {
        private val perDegree: Double
        private val x0: Int
        private val horizon: Int
        private val w: Int
        private val h: Int
        private val left: FloatArray
        private val right: FloatArray

        init {
            // The computer's own JDK reads the picture: Android has no javax.imageio, so it is out of reach when the
            // tests compile, and taken by name when they run. Headless, so reading a picture opens nothing on screen.
            System.setProperty("java.awt.headless", "true")
            val img = Class.forName("javax.imageio.ImageIO").getMethod("read", java.io.File::class.java).invoke(null, file)
                ?: error("$file: not a picture the JDK reads")
            val width = img.javaClass.getMethod("getWidth").invoke(img) as Int
            val height = img.javaClass.getMethod("getHeight").invoke(img) as Int
            val rgb = img.javaClass.getMethod("getRGB", Int::class.java, Int::class.java, Int::class.java, Int::class.java,
                IntArray::class.java, Int::class.java, Int::class.java)
            val eye = height / 2
            perDegree = width / 360.0
            x0 = (width / 2 - SPAN * perDegree).toInt() - BLOCK_W - SEARCH
            w = (2 * SPAN * perDegree).toInt() + 2 * (BLOCK_W + SEARCH)
            val y0 = (eye / 2 - TOP * perDegree).toInt()
            horizon = eye / 2 - y0
            h = ((TOP + BOTTOM) * perDegree).toInt() + BLOCK_H
            fun luma(top: Int) = (rgb.invoke(img, x0, top + y0, w, h, null, 0, w) as IntArray).let { px ->
                FloatArray(px.size) { i ->
                    val red = (px[i] shr 16) and 0xFF
                    val green = (px[i] shr 8) and 0xFF
                    val blue = px[i] and 0xFF
                    0.2126f * red + 0.7152f * green + 0.0722f * blue
                }
            }
            left = luma(0)
            right = luma(eye)
        }

        /** How alike the left eye's block at ([x], [y]) is to the right eye's [s] px along: normalised correlation. */
        private fun alike(x: Int, y: Int, s: Int): Double {
            var a = 0.0; var b = 0.0; var aa = 0.0; var bb = 0.0; var ab = 0.0
            for (j in 0 until BLOCK_H) {
                val row = (y + j) * w + x
                for (i in 0 until BLOCK_W) {
                    val u = left[row + i].toDouble(); val v = right[row + i + s].toDouble()
                    a += u; b += v; aa += u * u; bb += v * v; ab += u * v
                }
            }
            val n = (BLOCK_W * BLOCK_H).toDouble()
            val va = aa - a * a / n; val vb = bb - b * b / n
            return if (va <= 1e-6 || vb <= 1e-6) -1.0 else (ab - a * b / n) / sqrt(va * vb)
        }

        /**
         * What is near along the line of sight [azimuth]° from straight ahead, from [TOP] above the horizon to
         * [BOTTOM] below: the heights, in degrees from the horizon, of each block the eyes see best [NEAR_PX] or more
         * apart (the left eye's view of it further right), nearer than about ten metres, where the nearest screen
         * stands. As Scripts/env's check measures depth. Asking that a block also match clearly worse unshifted
         * lost the deck straight ahead, whose boards run across your view and look alike at any shift.
         */
        fun near(azimuth: Double): List<Double> {
            val x = (w / 2 + azimuth * perDegree).toInt() - BLOCK_W / 2
            return (0..h - BLOCK_H step STEP).filter { y ->
                var best = -2.0; var at = 0
                for (s in -SEARCH..SEARCH / 8) { val c = alike(x, y, s); if (c > best) { best = c; at = s } }
                at <= -NEAR_PX && best >= 0.7
            }.map { y -> (horizon - y - BLOCK_H / 2) / perDegree }
        }
    }

    private companion object {
        const val SPAN = 52.0
        const val TOP = 45.0
        const val BOTTOM = 62.0
        const val BLOCK_W = 64
        const val BLOCK_H = 24
        const val STEP = 12
        const val SEARCH = 72
        const val NEAR_PX = 4
        /** How far clear of anything nearer the screen's edges stay, in degrees: beyond half a block and the scan's step. */
        const val CLEAR_DEGREES = 1.5
    }
}
