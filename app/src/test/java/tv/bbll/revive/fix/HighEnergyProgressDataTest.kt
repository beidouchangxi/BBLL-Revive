package tv.bbll.revive.fix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
