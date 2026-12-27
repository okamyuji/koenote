package work.okamyuji.koenote.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DurationTest {
    @Test
    fun `1分未満は秒だけで表す`() {
        assertEquals("0秒", formatDuration(0))
        assertEquals("59秒", formatDuration(59))
    }

    @Test
    fun `1分からは分と秒で表す`() {
        assertEquals("1分0秒", formatDuration(60))
        assertEquals("6分20秒", formatDuration(380))
        assertEquals("59分59秒", formatDuration(3599))
    }

    @Test
    fun `1時間からは時間も付ける`() {
        assertEquals("1時間0分0秒", formatDuration(3600))
        assertEquals("1時間5分20秒", formatDuration(3920))
    }

    @Test
    fun `標本数を秒に切り捨てる`() {
        assertEquals(0, secondsOf(15_999))
        assertEquals(1, secondsOf(16_000))
    }
}
