package com.emilianozazueta.linkbridge;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

/** Opt-in smoke check; normal unit tests never require internet. */
public final class ArticleTitleLiveTest {
    @Test public void resolvesRealArticle() {
        String url = System.getenv("LINKBRIDGE_LIVE_TITLE_URL");
        String expected = System.getenv("LINKBRIDGE_LIVE_TITLE_EXPECTED");
        assumeTrue(url != null && expected != null);
        ArticleTitleFetcher fetcher = new ArticleTitleFetcher((address, timeout) -> {
            ArticleTitleFetcher.Page page = ArticleTitleFetcher.loadPage(address, timeout);
            // Opt-in diagnostics contain no URL, cookies, or page contents.
            System.out.println("Title lookup HTTP status: " + page.status + "; found title: " + !page.title.isEmpty());
            return page;
        });
        // Android uses HttpURLConnection, not the desktop JDK's HTTP/2 client.
        String previous = System.getProperty("jsoup.useHttpClient");
        try {
            System.setProperty("jsoup.useHttpClient", "false");
            assertEquals(expected, fetcher.fetch(url));
        } finally {
            if (previous == null) System.clearProperty("jsoup.useHttpClient");
            else System.setProperty("jsoup.useHttpClient", previous);
        }
    }
}
