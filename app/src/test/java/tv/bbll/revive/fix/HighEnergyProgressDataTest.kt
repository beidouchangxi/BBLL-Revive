package tv.bbll.revive.fix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.ui.player.HighEnergyBarController

class HighEnergyProgressDataTest {

    @Test
    fun normalize_returnsEmptyForEmptyOrNonPositiveInput() {
        assertEquals(0, HighEnergyProgressData.normalize(doubleArrayOf()).size)
        assertEquals(0, HighEnergyProgressData.normalize(doubleArrayOf(0.0, -5.0, Double.NaN)).size)
    }

    @Test
    fun normalize_producesBoundedSmoothedCurve() {
        val samples = DoubleArray(40) { idx -> if (idx == 20) 500.0 else (idx + 1).toDouble() }
        val normalized = HighEnergyProgressData.normalize(samples)

        assertEquals(samples.size, normalized.size)
        assertTrue(normalized.all { it in 0.0f..1.0f })
        // Peak around index 20 should be higher than start
        assertTrue(normalized[20] > normalized[0])
    }

    @Test
    fun parseAndNormalize_supportsLoaderModulesFormat() {
        val json = """
            {
              "modules": [
                {
                  "name": "pbp",
                  "version": "3.6.2",
                  "load_mode": "pbp",
                  "params": {
                    "data": {
                      "events": {
                        "default": [0, 120, 450, 1800, 900, 200]
                      },
                      "step_sec": 16
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val curve = HighEnergyProgressData.parseAndNormalize(json)
        assertEquals(6, curve.size)
        assertTrue(curve.all { it in 0.0f..1.0f })
        assertTrue(curve[3] > curve[0])
    }

    @Test
    fun parseAndNormalize_supportsLegacyEventsFormat() {
        val json = """{"events":{"default":[10, 50, 200, 40]}}"""
        val curve = HighEnergyProgressData.parseAndNormalize(json)
        assertEquals(4, curve.size)
        assertTrue(curve[2] > curve[0])
    }

    @Test
    fun parseAndNormalize_returnsEmptyForMalformedOrMissingEvents() {
        assertEquals(0, HighEnergyProgressData.parseAndNormalize("").size)
        assertEquals(0, HighEnergyProgressData.parseAndNormalize("not json").size)
        assertEquals(0, HighEnergyProgressData.parseAndNormalize("""{"modules":[]}""").size)
    }

    @Test
    fun buildRequestUrl_includesCidAidBvidAndLoaderFlag() {
        assertEquals(
            "https://bvc.bilivideo.com/pbp/data?cid=44797657797&aid=117846117980559&bvid=BV1YjSTzEEnb&r=loader",
            HighEnergyBarController.buildRequestUrl(44797657797L, 117846117980559L, "BV1YjSTzEEnb")
        )
        assertEquals(
            "https://bvc.bilivideo.com/pbp/data?cid=123&aid=456&r=loader",
            HighEnergyBarController.buildRequestUrl(123L, 456L, null)
        )
    }
}
