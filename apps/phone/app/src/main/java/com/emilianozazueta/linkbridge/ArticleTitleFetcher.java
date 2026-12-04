package com.emilianozazueta.linkbridge;

import org.jsoup.Connection;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.TimeUnit;

/** Anonymous, bounded HTTPS metadata lookup. No scripts, images, or browser cookies. */
final class ArticleTitleFetcher {
    static final int TIMEOUT_MS = 6000;
    static final int MAX_BODY_BYTES = 256 * 1024;

    interface Loader {
        Page load(String url, int timeoutMs) throws IOException;
    }

    static final class Page {
        final int status;
        final String location;
        final String title;

        Page(int status, String location, String title) {
            this.status = status;
            this.location = location;
            this.title = title;
        }
    }

    private final Loader loader;

    ArticleTitleFetcher() {
        this(ArticleTitleFetcher::loadPage);
    }

    static Page loadPage(String url, int timeout) throws IOException {
        Connection.Response response = Jsoup.connect(url)
            .userAgent("Mozilla/5.0 (compatible; LinkBridge/0.6.0; article-metadata lookup)")
            .header("Accept", "text/html,application/xhtml+xml")
            .timeout(timeout).maxBodySize(MAX_BODY_BYTES)
            .followRedirects(false).ignoreHttpErrors(true).execute();
        int status = response.statusCode();
        // Parse only successful HTML, never error-page titles or binary bodies.
        String type = response.contentType();
        boolean html = status == 200 && type != null &&
            (type.toLowerCase(java.util.Locale.ROOT).startsWith("text/html") ||
             type.toLowerCase(java.util.Locale.ROOT).startsWith("application/xhtml+xml"));
        String title = "";
        if (html) title = ArticleTitles.fromDocument(response.parse(), url);
        else response.bodyStream().close();
        return new Page(status, response.header("Location"), title);
    }

    ArticleTitleFetcher(Loader loader) {
        this.loader = loader;
    }

    String fetch(String originalUrl) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
        String current = originalUrl;
        try {
            for (int redirects = 0; redirects <= 5; redirects++) {
                if (Thread.currentThread().isInterrupted() || !canFetch(current)) return "";
                int remaining = (int) TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) return "";
                Page page = loader.load(current, remaining);
                if (page.status == 200) return ArticleTitles.useful(page.title, current);
                if (!(page.status == 301 || page.status == 302 || page.status == 303 ||
                      page.status == 307 || page.status == 308) || page.location == null) return "";
                current = URI.create(current).resolve(page.location).toString();
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // Offline, blocked, paywalled, malformed or non-HTML pages still transfer.
        }
        return "";
    }

    static boolean canFetch(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null &&
                uri.getRawUserInfo() == null;
        } catch (IllegalArgumentException error) {
            return false;
        }
    }
}
