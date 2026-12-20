package com.swiperapp.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildBaselineTest {
    @Test
    fun protocolRangeIsV1() {
        assertEquals(1, BuildConfig.PROTOCOL_MIN)
        assertEquals(1, BuildConfig.PROTOCOL_MAX)
    }
}
