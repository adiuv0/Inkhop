package com.emilianozazueta.linkbridge;

import com.linkbridge.protocol.WebAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public final class WebAddressTest {
    @Test public void acceptsWhatBrowsersOpenEvenWhenItIsNotAStrictUri() {
        for (String url : new String[]{
            "https://example.com", "http://example.com:8080/a", "https://example.com/a|b",
            "https://example.com/{id}", "https://example.com/?q=100%", "https://example.com/a^b",
            "https://example.com/[a]", "https://example.com/#a#b", "https://my_shop.example.com/",
            "https://b\u00fccher.example/", "https://example.com/caf\u00e9", "https://user@example.com/"}) {
            assertTrue(url, WebAddress.isUsable(url));
        }
    }
    @Test public void refusesWhatIsNotAWholeWebAddress() {
        for (String url : new String[]{
            null, "", "example.com", "ftp://example.com", "javascript:alert(1)", "https://", "https:///a",
            "https://?q=1", "https://user@/", "https://:80/", "https://example.com/a b", "https://exam ple.com",
            "https://example.com/a\nb", "https://example.com/a\u00a0b", "https://example.com/a\u0000"}) {
            assertFalse(url, WebAddress.isUsable(url));
        }
    }
    @Test public void readsTheHost() {
        assertEquals("www.example.com", WebAddress.host("https://user:pass@WWW.Example.com:443/a?b=c@d"));
        assertEquals("example.com", WebAddress.host("https://example.com?next=https://other.test/"));
        assertEquals("[::1]", WebAddress.host("http://[::1]:8080/"));
    }
}
