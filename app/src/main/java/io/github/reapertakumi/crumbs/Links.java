package io.github.reapertakumi.crumbs;

import android.net.Uri;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finding and tidying links in shared text. */
final class Links {
    private Links() {}

    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"]+");

    /** The first http(s) link in text, or null. A bare "example.com/page" also counts. */
    static String find(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        if (m.find()) return trimEnd(m.group());
        String t = text.trim();
        if (!t.contains(" ") && t.matches("(?i)^[a-z0-9-]+(\\.[a-z0-9-]+)+(/\\S*)?$")) return "https://" + t;
        return null;
    }

    private static String trimEnd(String u) {
        while (!u.isEmpty() && ".,;:!?)]}»'\"".indexOf(u.charAt(u.length() - 1)) >= 0) {
            // keep a ")" that closes a "(" inside the link (Wikipedia style)
            if (u.endsWith(")") && count(u, '(') >= count(u, ')')) break;
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static int count(String s, char ch) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ch) n++;
        return n;
    }

    /** What is left of the shared text once the link is taken out, used as the name. */
    static String titleFrom(String text, String url) {
        if (text == null) return "";
        String t = text.replace(url, " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("[\\s:|\\-–—]+$", "").trim();
        if (t.length() > 300 || t.matches("(?i)^https?://.*")) return "";
        return t;
    }

    private static final Set<String> TRACKERS = new HashSet<>(Arrays.asList(
            "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid",
            "mc_cid", "mc_eid", "igshid", "igsh", "_hsenc", "_hsmi", "mkt_tok", "oly_anon_id",
            "oly_enc_id", "vero_id", "wickedid", "rb_clickid", "s_cid", "ref_src", "ref_url"));

    /** Removes tracking parameters such as utm_source or fbclid. */
    static String clean(String url) {
        try {
            Uri u = Uri.parse(url);
            if (u.getQuery() == null) return url;
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            boolean yt = host.endsWith("youtube.com") || host.equals("youtu.be") || host.endsWith("spotify.com");
            boolean tw = host.equals("twitter.com") || host.equals("x.com") || host.endsWith(".twitter.com");
            Uri.Builder b = u.buildUpon().clearQuery();
            boolean changed = false;
            for (String pair : u.getEncodedQuery().split("&")) {
                if (pair.isEmpty()) continue;
                String name = Uri.decode(pair.split("=", 2)[0]).toLowerCase(Locale.ROOT);
                boolean drop = name.startsWith("utm_") || TRACKERS.contains(name)
                        || (yt && (name.equals("si") || name.equals("feature") && pair.contains("share")))
                        || (tw && (name.equals("s") || name.equals("t")));
                if (drop) changed = true;
                else b.encodedQuery(join(b.build().getEncodedQuery(), pair));
            }
            return changed ? b.build().toString() : url;
        } catch (Exception e) {
            return url;
        }
    }

    private static String join(String q, String pair) {
        return q == null || q.isEmpty() ? pair : q + "&" + pair;
    }

    /** A loose key for "is this already saved": no scheme, no www., no #part, no trailing slash. */
    static String key(String url) {
        String s = url.trim().toLowerCase(Locale.ROOT);
        s = s.replaceFirst("^https?://", "").replaceFirst("^www\\.", "");
        int h = s.indexOf('#');
        if (h >= 0) s = s.substring(0, h);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static boolean isHttp(String url) {
        return url != null && url.matches("(?i)^https?://[^\\s/]+.*");
    }

    /** "www.example.com" -> "example.com". */
    static String host(String url) {
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return url == null ? "" : url;
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return url == null ? "" : url;
        }
    }
}
