package com.fieldrepository.app.explorer

import com.fieldrepository.app.explorer.ui.ExplorerViewLinks
import org.junit.Assert.assertNull
import org.junit.Test

class ExplorerLinksTest {
    private val web = "https://portal.example.org"

    @QFeature("X1")
    @Test fun `links to other hosts, schemes or pages are not ours`() {
        assertNull(ExplorerViewLinks.parse("https://evil.example.com/data?viewId=v1", web))
        assertNull(ExplorerViewLinks.parse("http://portal.example.org/data?viewId=v1", web))
        assertNull(ExplorerViewLinks.parse("https://portal.example.org/set-password?token=x", web))
        assertNull(ExplorerViewLinks.parse("not a url", web))
    }
}
