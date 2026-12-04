package com.emilianozazueta.linkbridge;

import org.junit.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public final class ArticleTitleFetcherTest {
    @Test public void followsSubstackRedirectWithoutChangingOriginalUrl() {
        String original = "https://substack.com/home/post/p-215868474";
        String destination = "https://benthams.substack.com/p/insects-matter-more-than-people";
        List<String> requested = new ArrayList<>();
        ArticleTitleFetcher fetcher = new ArticleTitleFetcher((url, timeout) -> {
            requested.add(url);
            assertTrue(timeout > 0 && timeout <= ArticleTitleFetcher.TIMEOUT_MS);
            return url.equals(original)
                ? new ArticleTitleFetcher.Page(302, destination, "")
                : new ArticleTitleFetcher.Page(200, null, "Insects Matter More Than People");
        });
        LinkItem queued = LinkItem.create(original, "");
        LinkItem resolved = new LinkItem(queued.id, queued.url, fetcher.fetch(queued.url), queued.createdAt);
        assertEquals("Insects Matter More Than People", resolved.title);
        assertEquals(original, resolved.url);
        assertEquals(queued.id, resolved.id);
        assertEquals(2, requested.size());
        assertEquals(destination, requested.get(1));
    }
    @Test public void followsRelativeRedirect() {
        ArticleTitleFetcher fetcher = new ArticleTitleFetcher((url, timeout) -> url.endsWith("/start")
            ? new ArticleTitleFetcher.Page(307, "/article", "")
            : new ArticleTitleFetcher.Page(200, null, "Real headline"));
        assertEquals("Real headline", fetcher.fetch("https://site.test/start"));
    }
    @Test public void boundsRedirectLoops() {
        int[] count = {0};
        assertEquals("", new ArticleTitleFetcher((url, timeout) -> {
            count[0]++;
            return new ArticleTitleFetcher.Page(302, url, "");
        }).fetch("https://site.test/"));
        assertEquals(6, count[0]);
    }
    @Test public void networkFailureDoesNotBreakSending() {
        assertEquals("", new ArticleTitleFetcher((url, timeout) -> {
            throw new IOException("offline");
        }).fetch("https://site.test/"));
    }
    @Test public void errorPagesAreNotArticleTitles() {
        assertEquals("", new ArticleTitleFetcher((url, timeout) ->
            new ArticleTitleFetcher.Page(403, null, "Blocked")).fetch("https://site.test/"));
    }
    @Test public void refusesNonHttpsAndEmbeddedCredentials() {
        ArticleTitleFetcher fetcher = new ArticleTitleFetcher((url, timeout) -> {
            fail("This URL must not be fetched");
            return null;
        });
        for (String url : new String[]{"file:///private", "http://site.test/", "https://user:pass@site.test/", "https://", "not a URL"}) {
            assertEquals("", fetcher.fetch(url));
        }
    }
    @Test public void refusesDowngradeAndNonWebRedirects() {
        for (String redirect : new String[]{"http://site.test/", "intent://app", "https://user:pass@site.test/"}) {
            int[] count = {0};
            assertEquals("", new ArticleTitleFetcher((url, timeout) -> {
                count[0]++;
                return new ArticleTitleFetcher.Page(302, redirect, "");
            }).fetch("https://site.test/"));
            assertEquals(1, count[0]);
        }
    }
    @Test public void cancelledWorkDoesNotFetch() {
        Thread.currentThread().interrupt();
        try {
            assertEquals("", new ArticleTitleFetcher((url, timeout) -> {
                fail("Cancelled lookup must not start");
                return null;
            }).fetch("https://site.test/"));
        } finally {
            Thread.interrupted();
        }
    }
}
