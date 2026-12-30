package fishapp.core

import fishapp.core.api.BackendUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackendUrlTest {
    @Test fun fixesCommonTyping() {
        assertEquals("http://192.168.1.10:8000", BackendUrl.normalize("192.168.1.10:8000"))
        assertEquals("http://192.168.1.10:8000", BackendUrl.normalize("  http://192.168.1.10:8000/ "))
        assertEquals("https://fish.example/api", BackendUrl.normalize("https://fish.example/api/"))
    }

    @Test fun rejectsWhatCannotBeAnAddress() {
        listOf("", "   ", "http://", "ftp://x", "http://a b", "http://user:pw@host", "http://host:port").forEach {
            assertNull(BackendUrl.normalize(it), "'$it'")
        }
    }
}
