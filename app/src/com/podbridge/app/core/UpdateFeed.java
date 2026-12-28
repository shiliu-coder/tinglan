package com.podbridge.app.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** GitHub Releases API feed parser and version policy for in-app updates. */
public final class UpdateFeed {
    private UpdateFeed() {
    }

    public static final class Asset {
        public final String name;
        public final String url;
        public final long size;
        public final String digest;
        public final String contentType;

        Asset(String name, String url, long size, String digest, String contentType) {
            this.name = name == null ? "" : name;
            this.url = url == null ? "" : url;
            this.size = size;
            this.digest = digest == null ? "" : digest;
            this.contentType = contentType == null ? "" : contentType;
        }

        public String sha256() {
            return sha256FromDigest(digest);
        }
    }

    public static final class Release {
        public final String tag;
        public final String title;
        public final String notes;
        public final String htmlUrl;
        public final String publishedAt;
        public final List<Asset> assets;

        Release(String tag, String title, String notes, String htmlUrl, String publishedAt, List<Asset> assets) {
            this.tag = tag == null ? "" : tag;
            this.title = title == null ? "" : title;
            this.notes = notes == null ? "" : notes;
            this.htmlUrl = htmlUrl == null ? "" : htmlUrl;
            this.publishedAt = publishedAt == null ? "" : publishedAt;
            this.assets = assets;
        }

        public String version() {
            return normalizeTag(tag);
        }
    }

    public static Release parseRelease(String json) {
        try {
            Object root = MiniJson.parse(json);
            if (!(root instanceof Map)) return null;
            Map<?, ?> m = (Map<?, ?>) root;
            String tag = str(m.get("tag_name"));
            if (tag.isEmpty()) return null;
            List<Asset> assets = new ArrayList<>();
            Object arr = m.get("assets");
            if (arr instanceof List) {
                for (Object o : (List<?>) arr) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> a = (Map<?, ?>) o;
                    String name = str(a.get("name"));
                    String url = str(a.get("browser_download_url"));
                    if (name.isEmpty() || url.isEmpty()) continue;
                    long size = 0;
                    Object sz = a.get("size");
                    if (sz instanceof Number) size = ((Number) sz).longValue();
                    assets.add(new Asset(name, url, size, str(a.get("digest")), str(a.get("content_type"))));
                }
            }
            return new Release(tag, str(m.get("name")), str(m.get("body")), str(m.get("html_url")),
                    str(m.get("published_at")), assets);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** Picks the release APK (prefers non-debug TingLan builds, then any non-debug APK). */
    public static Asset pickApk(Release r) {
        if (r == null) return null;
        Asset best = null;
        int bestScore = -1;
        for (Asset a : r.assets) {
            String n = a.name.toLowerCase(Locale.ROOT);
            if (!n.endsWith(".apk") || n.contains("debug")) continue;
            int score = 1;
            if (n.contains("tinglan")) score += 2;
            if (n.contains("podbridge")) score += 1;
            if (score > bestScore) {
                bestScore = score;
                best = a;
            }
        }
        return best;
    }

    public static String normalizeTag(String tag) {
        if (tag == null) return "";
        String s = tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int cut = s.indexOf('-');
        if (cut > 0) s = s.substring(0, cut);
        int plus = s.indexOf('+');
        if (plus > 0) s = s.substring(0, plus);
        return s.trim();
    }

    public static boolean isNewer(String currentVersion, Release r) {
        if (r == null) return false;
        String latest = r.version();
        if (latest.isEmpty()) return false;
        return compareVersions(latest, currentVersion) > 0;
    }

    /** Dotted numeric comparison; non-numeric leading tokens count as zero. */
    public static int compareVersions(String a, String b) {
        String[] pa = normalizeTag(a).split("\\.");
        String[] pb = normalizeTag(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long va = i < pa.length ? leadingNumber(pa[i]) : 0;
            long vb = i < pb.length ? leadingNumber(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    private static long leadingNumber(String s) {
        int i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
        if (i == 0) return 0;
        try {
            return Long.parseLong(s.substring(0, i));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String sha256FromDigest(String digest) {
        if (digest == null) return null;
        String d = digest.trim();
        int colon = d.indexOf(':');
        if (colon >= 0) d = d.substring(colon + 1);
        d = d.trim().toLowerCase(Locale.ROOT);
        return d.matches("[0-9a-f]{64}") ? d : null;
    }
}
