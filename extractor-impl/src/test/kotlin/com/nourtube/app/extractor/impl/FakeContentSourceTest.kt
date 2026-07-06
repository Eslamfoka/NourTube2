package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeContentSourceTest {

    @Test
    fun `fetchHome returns a non-empty sample list`() = runTest {
        val result = FakeContentSource().fetchHome()

        assertTrue(result is AppResult.Success)
        assertTrue((result as AppResult.Success).value.isNotEmpty())
    }

    @Test
    fun `search filters sample videos by title case-insensitively`() = runTest {
        val result = FakeContentSource().search("sintel")

        assertTrue(result is AppResult.Success)
        val titles = (result as AppResult.Success).value.map { it.title }
        assertTrue(titles.all { it.contains("Sintel", ignoreCase = true) })
        assertTrue(titles.isNotEmpty())
    }
}
