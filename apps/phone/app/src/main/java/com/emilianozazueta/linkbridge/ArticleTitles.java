package com.emilianozazueta.linkbridge;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.net.URI;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Title selection is independent of Android and never changes the destination URL. */
final class ArticleTitles {
    private static final Pattern ARTICLE_PATH = Pattern.compile("/(?:p|posts?)/([^/]+)/*$");

    static String useful(String candidate, String url) {
        if (candidate == null) return "";
        String title = candidate.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        String lower = title.toLowerCase(Locale.ROOT);
        if (title.isEmpty() || LinkItem.isHttpUrl(title) ||
            lower.equals(LinkItem.cleanTitle("", url).toLowerCase(Locale.ROOT)) ||
            lower.matches("(?:www\\.)?(?:open\\.)?substack(?:\\.com)?/?") ||
            lower.matches("(?:open|read|sign in|subscribe)(?: to| on| in)? substack") ||
            lower.matches("just a moment[.!…]*|access denied|attention required!.*|sign in|log in|404(?: .*)?|page not found")) {
            return "";
        }
        return LinkItem.cleanTitle(title, url);
    }

    static String fromShare(String subject, String extraTitle, String shared, String url) {
        for (String candidate : new String[]{subject, extraTitle}) {
            String title = useful(candidate, url);
            if (!title.isEmpty()) return title;
        }
        // Many apps put "Article title\nhttps://..." in EXTRA_TEXT instead.
        String remainder = shared == null ? "" : shared.replace(url, "").trim();
        if (remainder.length() <= 200 && !remainder.contains("http://") && !remainder.contains("https://")) {
            return useful(remainder, url);
        }
        return "";
    }

    static String fromHtml(String html, String url) {
        return fromDocument(Jsoup.parse(html, url), url);
    }

    static String fromDocument(Document document, String url) {
        String title = titleFromDocument(document, url);
        if (title.isEmpty()) return "";
        String author = authorFromDocument(document);
        return author.isEmpty() ? title : LinkItem.cleanTitle(author + ", " + title, url);
    }

    private static String titleFromDocument(Document document, String url) {
        for (String key : new String[]{"og:title", "twitter:title"}) {
            for (Element meta : document.select("meta[content]")) {
                if (key.equalsIgnoreCase(meta.attr("property")) || key.equalsIgnoreCase(meta.attr("name"))) {
                    String title = useful(meta.attr("content"), url);
                    if (!title.isEmpty()) return title;
                }
            }
        }
        return useful(document.title(), url);
    }

    static String authorFromDocument(Document document) {
        for (Element meta : document.select("meta[content]")) {
            if ("author".equalsIgnoreCase(meta.attr("name")) ||
                "article:author".equalsIgnoreCase(meta.attr("property"))) {
                String author = cleanAuthor(meta.attr("content"));
                if (!author.isEmpty()) return author;
            }
        }
        for (Element script : document.select("script[type=application/ld+json]")) {
            try {
                String author = articleAuthor(new JSONTokener(script.data()).nextValue(), 0);
                if (!author.isEmpty()) return author;
            } catch (Exception ignored) {
                // Invalid structured data must not prevent a title or link transfer.
            }
        }
        return "";
    }

    private static String articleAuthor(Object node, int depth) {
        if (depth > 8) return "";
        if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String value = articleAuthor(array.opt(i), depth + 1);
                if (!value.isEmpty()) return value;
            }
        } else if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String type = object.optString("@type", "");
            if (type.contains("Article") || type.contains("BlogPosting")) {
                String author = authorNames(object.opt("author"));
                if (!author.isEmpty()) return author;
            }
            return articleAuthor(object.opt("@graph"), depth + 1);
        }
        return "";
    }

    private static String authorNames(Object node) {
        if (node instanceof String) return cleanAuthor((String) node);
        if (node instanceof JSONObject) return cleanAuthor(((JSONObject) node).optString("name", ""));
        if (node instanceof JSONArray) {
            java.util.List<String> names = new java.util.ArrayList<>();
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < Math.min(array.length(), 8); i++) {
                Object author = array.opt(i);
                if (author instanceof JSONArray) continue;
                String name = authorNames(author);
                if (!name.isEmpty() && !names.contains(name)) names.add(name);
            }
            return cleanAuthor(String.join(" & ", names));
        }
        return "";
    }

    private static String cleanAuthor(String raw) {
        String name = raw.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        if (name.isEmpty() || LinkItem.isHttpUrl(name) || name.length() > 120) return "";
        return name;
    }

    static String fallback(String url) {
        try {
            Matcher article = ARTICLE_PATH.matcher(URI.create(url).getRawPath());
            if (article.find()) {
                String slug = URLDecoder.decode(article.group(1).replace("+", "%2B"), "UTF-8");
                // Numeric Substack IDs are not titles. Do not invent one from them.
                if (!slug.matches("(?:p-)?\\d+") && slug.contains("-")) {
                    String label = useful(slug.replace('-', ' '), url);
                    if (!label.isEmpty()) return label;
                }
            }
        } catch (Exception ignored) {
        }
        return LinkItem.cleanTitle("", url);
    }
}
