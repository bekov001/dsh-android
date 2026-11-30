package app.dsh.mobile

import app.dsh.mobile.data.plainText
import app.dsh.mobile.data.previewOf
import org.junit.Assert.assertEquals
import org.junit.Test

class PlainTextTest {
    @Test
    fun `a markdown reply becomes one plain line`() {
        assertEquals(
            "Done! Waves 1 and 2 are live: 1. GitHub (packaging) see the repo",
            plainText("**Done!** Waves 1 and 2 are live:\n### 1. GitHub (`packaging`)\n- see [the repo](https://x.y)"),
        )
    }

    @Test
    fun `a preview is the first line of a reply without markdown`() {
        assertEquals(
            "The 1:1 is now Thursday 09:30, invite updated.",
            previewOf("\nThe 1:1 is now **Thursday 09:30**, invite updated.\n\n### What changed"),
        )
        assertEquals("How they differ", previewOf("## How they differ\n- **pgvector**"))
    }
}
