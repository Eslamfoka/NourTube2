package com.nourtube.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins [ApkUpdateInstaller.parseContentRangeTotal]: a 416 response's `Content-Range` header is how
 * the resumable updater learns that a kept partial file is already the whole APK.
 */
class ApkUpdateInstallerTest {

    @Test
    fun `parses the total from a bytes star-slash-total header`() {
        assertEquals(122_368_091L, ApkUpdateInstaller.parseContentRangeTotal("bytes */122368091"))
    }

    @Test
    fun `rejects missing or malformed headers`() {
        assertNull(ApkUpdateInstaller.parseContentRangeTotal(null))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal(""))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal("bytes */abc"))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal("bytes */0"))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal("bytes 0-100/200"))
    }
}
