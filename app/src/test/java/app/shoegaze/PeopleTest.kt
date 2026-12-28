package app.shoegaze

import app.shoegaze.engine.People
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/** Checks the plain-Kotlin network against what Google's own runtime answered for the same picture. */
class PeopleTest {
    @Test fun findsThePersonLikeTheOriginalModelDoes() {
        val net = People(File("src/main/assets/people.bin").inputStream()); val n = People.SIZE
        val src = ImageIO.read(javaClass.getResource("/people/in.png")); val ref = ImageIO.read(javaClass.getResource("/people/out.png")).raster
        val px = IntArray(n * n) { src.getRGB(it % n, it / n) and 0xFFFFFF }
        net.find(px); val t = System.nanoTime(); val got = net.find(px); println("people: ${(System.nanoTime() - t) / 1_000_000} ms")
        val off = got.indices.map { abs(got[it] - ref.getSample(it % n, it / n, 0) / 255f) }
        assertTrue("average ${off.average()}, worst ${off.max()}", off.average() < 0.004 && off.max() < 0.08)
    }
}
