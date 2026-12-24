package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCapabilityDetectorTest {

    @Test
    fun `formatResolutionTier maps standard UHD and HD dimensions`() {
        assertEquals("8K", DeviceCapabilityDetector.formatResolutionTier(7680, 4320))
        assertEquals("4K", DeviceCapabilityDetector.formatResolutionTier(3840, 2160))
        assertEquals("4K", DeviceCapabilityDetector.formatResolutionTier(4096, 2160))
        assertEquals("2K", DeviceCapabilityDetector.formatResolutionTier(2560, 1440))
        assertEquals("1080P", DeviceCapabilityDetector.formatResolutionTier(1920, 1080))
        assertEquals("720P", DeviceCapabilityDetector.formatResolutionTier(1280, 720))
        assertEquals("", DeviceCapabilityDetector.formatResolutionTier(0, 0))
    }

    @Test
    fun `shortBadge reflects hardware software and unsupported tiers`() {
        val hw = DeviceCapabilityDetector.CodecSupport("HEVC", "video/hevc", true, true, "4K", "c2.mtk.hevc.decoder")
        val sw = DeviceCapabilityDetector.CodecSupport("AV1", "video/av01", false, true, "", "c2.android.av1.decoder")
        val none = DeviceCapabilityDetector.CodecSupport("AV1", "video/av01", false, false, "", "")

        assertEquals("HEVC(硬解 4K)", hw.shortBadge())
        assertEquals("AV1(软解)", sw.shortBadge())
        assertEquals("AV1(不支持)", none.shortBadge())
    }
}
