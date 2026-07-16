package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalVideoRegistryTest {

    @Test
    fun `register returns an external id that resolves back to the url and title`() {
        val registry = ExternalVideoRegistry()
        val id = registry.register("https://cdn.example.com/a.mp4", "A clip")

        assertTrue(ExternalVideoRegistry.isExternalId(id))
        assertEquals(ExternalVideo("https://cdn.example.com/a.mp4", "A clip"), registry.resolve(id))
    }

    @Test
    fun `distinct registrations get distinct ids`() {
        val registry = ExternalVideoRegistry()
        assertFalse(registry.register("https://x/1.mp4", "1") == registry.register("https://x/2.mp4", "2"))
    }

    @Test
    fun `unknown id resolves to null and youtube ids are not external`() {
        assertNull(ExternalVideoRegistry().resolve("ext_999"))
        assertFalse(ExternalVideoRegistry.isExternalId("dQw4w9WgXcQ"))
    }
}
