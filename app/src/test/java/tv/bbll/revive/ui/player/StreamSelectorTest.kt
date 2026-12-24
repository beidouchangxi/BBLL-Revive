package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import tv.bbll.revive.model.player.DashInfoModel
import tv.bbll.revive.model.player.DashMediaModel

class StreamSelectorTest {

    private val gson = Gson()

    private fun media(id: Int, codecid: Int, codecs: String, bw: Int = 1000): DashMediaModel {
        val json = """{"id":$id,"codecid":$codecid,"codecs":"$codecs","bandwidth":$bw,"base_url":"https://example.com/$id/$codecs"}"""
        return gson.fromJson(json, DashMediaModel::class.java)
    }

    @Test
    fun selectVideoStream_matchesPreferredCodecAndFallsBackDownward() {
        val videos = listOf(
            media(80, 7, "avc1.640028"),
            media(80, 12, "hev1.1.6.L120.90"),
            media(80, 13, "av01.0.08M.08"),
            media(64, 7, "avc1.64001F")
        )

        // Request 4K (120) which is absent -> falls back to 80 with AV1
        val av1 = StreamSelector.selectVideoStream(videos, preferredQuality = 120, preferredCodec = "AV1")
        assertNotNull(av1)
        assertEquals(80, av1!!.id)
        assertEquals(13, av1.codecid)

        // Request 80 with AVC -> picks AVC
        val avc = StreamSelector.selectVideoStream(videos, preferredQuality = 80, preferredCodec = "AVC")
        assertEquals(7, avc!!.codecid)

        // Request 64 with HEVC (not available at 64) -> falls back to available 64 stream
        val fallback = StreamSelector.selectVideoStream(videos, preferredQuality = 64, preferredCodec = "HEVC")
        assertEquals(64, fallback!!.id)
        assertEquals(7, fallback.codecid)
    }

    @Test
    fun selectAudioStream_matchesBitrateAndDolbyFlac() {
        val dashJson = """
            {
              "audio": [
                {"id": 30216, "bandwidth": 64000, "base_url": "https://a/64"},
                {"id": 30232, "bandwidth": 132000, "base_url": "https://a/132"},
                {"id": 30280, "bandwidth": 192000, "base_url": "https://a/192"}
              ],
              "dolby": {
                "type": 2,
                "audio": [{"id": 30250, "bandwidth": 384000, "base_url": "https://a/dolby"}]
              },
              "flac": {
                "display": true,
                "audio": {"id": 30251, "bandwidth": 960000, "base_url": "https://a/flac"}
              }
            }
        """.trimIndent()
        val dash = gson.fromJson(dashJson, DashInfoModel::class.java)

        assertEquals(30251, StreamSelector.selectAudioStream(dash, "Hi-Res")?.id)
        assertEquals(30250, StreamSelector.selectAudioStream(dash, "杜比全景声")?.id)
        assertEquals(30280, StreamSelector.selectAudioStream(dash, "192Kbps")?.id)
        assertEquals(30232, StreamSelector.selectAudioStream(dash, "132Kbps")?.id)
        assertEquals(30216, StreamSelector.selectAudioStream(dash, "64Kbps")?.id)
    }
}
