package com.nourtube.app.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewCountFormattingTest {

    @Test
    fun `formats zero as raw zero`() {
        assertEquals("0", formatViewCount(0))
    }

    @Test
    fun `formats sub-thousand counts as the raw number`() {
        assertEquals("999", formatViewCount(999))
    }

    @Test
    fun `formats exactly one thousand as 1K`() {
        assertEquals("1K", formatViewCount(1_000))
    }

    @Test
    fun `formats thousands as whole-number K, truncating remainder`() {
        assertEquals("51K", formatViewCount(51_234))
    }

    @Test
    fun `formats just under one million as 999K`() {
        assertEquals("999K", formatViewCount(999_999))
    }

    @Test
    fun `formats exactly one million as 1M`() {
        assertEquals("1M", formatViewCount(1_000_000))
    }

    @Test
    fun `formats millions with one decimal place`() {
        assertEquals("3.4M", formatViewCount(3_400_000))
    }

    @Test
    fun `trims a trailing point-zero for whole millions`() {
        assertEquals("12M", formatViewCount(12_000_000))
    }

    @Test
    fun `formats just under one billion as 999point9M`() {
        assertEquals("999.9M", formatViewCount(999_900_000))
    }

    @Test
    fun `formats exactly one billion as 1B`() {
        assertEquals("1B", formatViewCount(1_000_000_000))
    }

    @Test
    fun `formats billions with one decimal place`() {
        assertEquals("1.5B", formatViewCount(1_500_000_000))
    }

    @Test
    fun `clamps negative values to zero`() {
        assertEquals("0", formatViewCount(-5))
    }
}
