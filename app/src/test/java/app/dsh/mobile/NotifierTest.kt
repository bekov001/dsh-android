package app.dsh.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class NotifierTest {
    @Test
    fun `a markdown reply becomes one plain line`() {
        assertEquals(
            "Done! Waves 1 and 2 are live: 1. GitHub (packaging) see the repo",
            Notifier.plain("**Done!** Waves 1 and 2 are live:\n### 1. GitHub (`packaging`)\n- see [the repo](https://x.y)"),
        )
    }
}
