package org.adaway.ui.check;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class DomainCheckActivityTest {
    @Test
    public void normalizesTypedDomains() {
        assertEquals("ads.example.com", DomainCheckActivity.normalize("  Ads.Example.COM "));
        assertEquals("ads.example.com", DomainCheckActivity.normalize("https://ads.example.com/path?query#hash"));
        assertEquals("ads.example.com", DomainCheckActivity.normalize("http://user@ads.example.com:8080/"));
        assertEquals("example.com", DomainCheckActivity.normalize("*.example.com"));
        assertEquals("example.com", DomainCheckActivity.normalize("example.com."));
        // Typed with a CJK input method
        assertEquals("ads.example.com", DomainCheckActivity.normalize("ａｄｓ．ｅｘａｍｐｌｅ。com"));
        assertEquals("https", DomainCheckActivity.normalize("ＨＴＴＰＳ："));
        assertEquals("xn--fiqs8s.example", DomainCheckActivity.normalize("中国.example"));
        assertEquals("", DomainCheckActivity.normalize("bad host.com"));
    }

    @Test
    public void listsParentWildcards() {
        assertEquals(Arrays.asList("a.b.example.com", "*.b.example.com", "*.example.com"),
                DomainCheckActivity.getCandidates("a.b.example.com"));
        assertEquals(Arrays.asList("example.com"), DomainCheckActivity.getCandidates("example.com"));
    }
}
