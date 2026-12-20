package com.swiperapp.tv

import com.swiperapp.tv.probe.SampledImageDecoder
import org.junit.Assert.assertEquals
import org.junit.Test

class SampledImageDecoderTest {
    @Test
    fun fourKIsDownsampledFor720pTarget() {
        assertEquals(2, SampledImageDecoder.calculateSampleSize(3840, 2160, 1280, 720))
    }

    @Test
    fun smallSourceIsNotUpscaledBySampling() {
        assertEquals(1, SampledImageDecoder.calculateSampleSize(640, 480, 1920, 1080))
    }
}
