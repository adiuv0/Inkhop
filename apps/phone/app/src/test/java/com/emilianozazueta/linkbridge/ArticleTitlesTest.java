package com.emilianozazueta.linkbridge;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ArticleTitlesTest {
    @Test public void combinesAuthorAndTitleWithoutQuoteWrappers() {
        assertEquals("Bentham's Bulldog, Insects Matter More Than People", ArticleTitles.fromHtml(
            "<meta name='author' content='Bentham&#39;s Bulldog'><meta property='og:title' content='Insects Matter More Than People'>", "https://benthams.substack.com/p/test"));
    }
    @Test public void readsJsonLdBylinesButNeverSubstitutesPublisherOrProfileUrl() {
        assertEquals("Ada & Bob, Article", ArticleTitles.fromHtml(
            "<title>Article</title><meta property='article:author' content='https://site.test/profile'><script type='application/ld+json'>{\"@graph\":[{\"@type\":\"NewsArticle\",\"author\":[{\"name\":\"Ada\"},{\"name\":\"Bob\"}],\"publisher\":{\"name\":\"Not the author\"}}]}</script>", "https://site.test/p/test"));
        assertEquals("Article", ArticleTitles.fromHtml("<title>Article</title><script type='application/ld+json'>{\"@type\":\"NewsArticle\",\"publisher\":{\"name\":\"Not the author\"}}</script>", "https://site.test/p/test"));
    }
    @Test public void brokenStructuredDataStillKeepsTheTitle() {
        assertEquals("Article", ArticleTitles.fromHtml("<title>Article</title><script type='application/ld+json'>{broken</script>", "https://site.test/p/test"));
    }
    private static final String URL = "https://open.substack.com/pub/example/p/a-real-article?r=abc#part";

    @Test public void subjectTakesPrecedence() {
        assertEquals("Author's headline", ArticleTitles.fromShare("Author's headline", "Preview", URL, URL));
    }
    @Test public void readsExtraTitleWhenSubjectIsGeneric() {
        assertEquals("The headline", ArticleTitles.fromShare("open.substack.com", "The headline", URL, URL));
    }
    @Test public void readsTitleBesideSharedUrl() {
        assertEquals("The headline", ArticleTitles.fromShare(null, null, "The headline\n" + URL, URL));
    }
    @Test public void urlOnlyShareNeedsLookup() {
        assertEquals("", ArticleTitles.fromShare(null, null, URL, URL));
        assertEquals("", ArticleTitles.useful("Substack", URL));
        assertEquals("", ArticleTitles.useful("open.substack.com", URL));
    }
    @Test public void prefersOpenGraphAndDecodesEntities() {
        assertEquals("Fish & chips: “why?”", ArticleTitles.fromHtml(
            "<title>Site name</title><meta name='twitter:title' content='Twitter'>" +
            "<meta content='Fish &amp; chips: &ldquo;why?&rdquo;' property='og:title'>", URL));
    }
    @Test public void usesTwitterWhenOpenGraphIsMissingOrGeneric() {
        assertEquals("Real story", ArticleTitles.fromHtml(
            "<meta property='og:title' content='Substack'><meta name='twitter:title' content='Real story'>", URL));
    }
    @Test public void fallsBackToHtmlTitle() {
        assertEquals("A & B", ArticleTitles.fromHtml("<title> A &amp; B </title>", URL));
    }
    @Test public void ignoresChallengeAndEmptyPages() {
        assertEquals("", ArticleTitles.fromHtml("<title>Just a moment...</title>", URL));
        assertEquals("", ArticleTitles.fromHtml("<title>404 Not Found</title>", URL));
        assertEquals("", ArticleTitles.fromHtml("<p>No title</p>", URL));
    }
    @Test public void normalizesWhitespaceAndPreservesUnicode() {
        assertEquals("Café 🦋 story", ArticleTitles.fromHtml(
            "<meta property='OG:TITLE' content=' Café&nbsp; 🦋\n story '>", URL));
    }
    @Test public void offlineArticleSlugIsBetterThanRedirectHostname() {
        assertEquals("a real article", ArticleTitles.fallback(URL));
        assertEquals("café a+b", ArticleTitles.fallback("https://site.test/p/caf%C3%A9-a%2Bb"));
    }
    @Test public void doesNotInventTitlesFromNumericIds() {
        assertEquals("substack.com", ArticleTitles.fallback("https://substack.com/home/post/p-215868474"));
        assertEquals("site.test", ArticleTitles.fallback("https://site.test/"));
    }
    @Test public void keepsLongTitlesWithinProtocolLimit() {
        String title = ArticleTitles.fromHtml("<title>" + new String(new char[500]).replace("\0", "🦋") + "</title>", URL);
        assertTrue(title.codePointCount(0, title.length()) <= 160);
        assertFalse(Character.isHighSurrogate(title.charAt(title.length() - 1)));
    }
}
