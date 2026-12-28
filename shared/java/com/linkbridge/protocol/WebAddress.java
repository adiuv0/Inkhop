package com.linkbridge.protocol;

import java.util.Locale;

/**
 * The one test of a web address that both apps use, so that the phone never
 * queues a link the Supernote refuses. It is deliberately looser than
 * java.net.URI: browsers open addresses with characters such as | { } or a bare
 * %, people share them, and Inkhop passes them on unchanged.
 */
public final class WebAddress {
    private WebAddress() { }

    /** An http(s) address with a host and without spaces or control characters. */
    public static boolean isUsable(String url) {
        return host(url) != null;
    }

    /** The host in lower case, or null when this is not a usable web address. */
    public static String host(String url) {
        if (url == null) return null;
        int start = url.startsWith("https://") ? 8 : url.startsWith("http://") ? 7 : -1;
        if (start < 0) return null;
        for (int i = start; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)) return null;
        }
        int end = start;
        while (end < url.length() && "/?#\\".indexOf(url.charAt(end)) < 0) end++;
        String host = url.substring(start, end);
        host = host.substring(host.lastIndexOf('@') + 1);
        host = host.replaceFirst(":\\d*$", "");
        return host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
    }
}
