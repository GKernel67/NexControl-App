import com.nexcontrol.protocol.freerdp.NetworkStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The codec label shows what the server actually sent (bits recorded by the native codec probe). */
class NetworkStatsTest {
    private fun gfx(codecId: Int) = 1 shl (16 + codecId)

    @Test
    fun nothingReceivedMeansNoLabel() = assertNull(NetworkStats.codecLabel(0))

    @Test
    fun legacyBitmapUpdates() {
        assertEquals("Bitmap (interleaved)", NetworkStats.codecLabel(1 shl 1))
        assertEquals("Bitmap (planar) + RemoteFX", NetworkStats.codecLabel((1 shl 2) or (1 shl 3)))
    }

    @Test
    fun graphicsPipelineCodecsAreGrouped() {
        assertEquals("GFX ClearCodec + H.264 AVC420", NetworkStats.codecLabel(gfx(0x0B) or gfx(0x08)))
        assertEquals("GFX RemoteFX progressive", NetworkStats.codecLabel(gfx(0x09) or gfx(0x0D)))
        assertEquals("GFX codec 0x07", NetworkStats.codecLabel(gfx(0x07)))
    }
}
