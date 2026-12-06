package org.adaway.ui.check

import org.junit.Assert.assertEquals
import org.junit.Test

class DomainNamesTest {
    @Test
    fun normalizesTypedDomains() {
        assertEquals("ads.example.com", DomainNames.normalize("  Ads.Example.COM "))
        assertEquals("ads.example.com", DomainNames.normalize("https://ads.example.com/path?query#hash"))
        assertEquals("ads.example.com", DomainNames.normalize("http://user@ads.example.com:8080/"))
        assertEquals("example.com", DomainNames.normalize("*.example.com"))
        assertEquals("example.com", DomainNames.normalize("example.com."))
    }

    @Test
    fun normalizesCjkInput() {
        assertEquals("ads.example.com", DomainNames.normalize("ａｄｓ．ｅｘａｍｐｌｅ。com"))
        assertEquals("https", DomainNames.normalize("ＨＴＴＰＳ："))
        assertEquals("xn--fiqs8s.example", DomainNames.normalize("中国.example"))
        assertEquals("", DomainNames.normalize("bad host.com"))
    }

    @Test
    fun listsParentWildcards() {
        assertEquals(listOf("a.b.example.com", "*.b.example.com", "*.example.com"),
            DomainNames.candidates("a.b.example.com"))
        assertEquals(listOf("example.com"), DomainNames.candidates("example.com"))
        assertEquals(listOf("localhost"), DomainNames.candidates("localhost"))
    }
}
