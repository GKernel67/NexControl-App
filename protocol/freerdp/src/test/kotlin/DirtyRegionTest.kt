import com.nexcontrol.protocol.freerdp.DirtyRegion
import com.nexcontrol.protocol.freerdp.DirtyRegion.Box
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirtyRegionTest {
    @Test
    fun aMovingWindowUploadsItsOldAndNewPlaceNotTheGapBetween() {
        val region = DirtyRegion()
        region.add(0, 0, 400, 300) // where the window was
        region.add(1000, 600, 1400, 900) // where it is now
        val boxes = region.take()
        assertEquals(listOf(Box(0, 0, 400, 300), Box(1000, 600, 1400, 900)), boxes)
        assertTrue(region.isEmpty)
    }

    @Test
    fun overlappingAndAdjacentUpdatesMerge() {
        val region = DirtyRegion()
        region.add(0, 0, 100, 100)
        region.add(50, 50, 150, 150)
        region.add(150, 0, 250, 150) // touches the merged box: barely any extra area
        assertEquals(listOf(Box(0, 0, 250, 150)), region.take())
    }

    @Test
    fun manySmallBoxesCollapseSoTheCountStaysBoundedAndEverythingIsCovered() {
        val region = DirtyRegion(maxBoxes = 4)
        val added = (0 until 6).map { i -> Box(i * 300, i * 300, i * 300 + 10, i * 300 + 10) }
        added.forEach(region::add)
        val boxes = region.take()
        assertTrue(boxes.size <= 4, "at most maxBoxes uploads per frame: $boxes")
        for (a in added) {
            assertTrue(boxes.any { it.left <= a.left && it.top <= a.top && it.right >= a.right && it.bottom >= a.bottom }, "$a not covered by $boxes")
        }
    }

    @Test
    fun emptyRectanglesAreIgnored() {
        val region = DirtyRegion()
        region.add(10, 10, 10, 50)
        region.add(10, 10, 5, 5)
        assertTrue(region.isEmpty)
    }
}
