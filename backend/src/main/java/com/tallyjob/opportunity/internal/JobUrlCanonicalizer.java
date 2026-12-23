package com.tallyjob.opportunity.internal;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pure URL canonicalizer for job identity matching. Returns null for invalid or oversize URLs. */
public final class JobUrlCanonicalizer {
    private static final int MAX_UTF8_BYTES = 2048;
    private static final Set<String> TRACKING_PARAMS = Set.of(
            "fbclid", "gclid", "mc_cid", "mc_eid", "trk", "trkinfo", "refid", "trackingid"
    );

    private JobUrlCanonicalizer() {}

    public static String canonicalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        String rawScheme = uri.getScheme();
        String rawHost = uri.getHost();
        if (rawScheme == null || rawHost == null || rawHost.isBlank()) {
            return null;
        }
        String scheme = rawScheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return null;
        }
        String host = rawHost.toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        if ((scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443)) {
            port = -1;
        }
        String path = uri.getRawPath();
        if (path == null) {
            path = "";
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        String query = canonicalQuery(uri.getRawQuery());

        StringBuilder result = new StringBuilder();
        result.append(scheme).append("://").append(host);
        if (port > 0) {
            result.append(':').append(port);
        }
        result.append(path);
        if (query != null) {
            result.append('?').append(query);
        }
        String canonical = result.toString();
        if (canonical.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            return null;
        }
        return canonical;
    }

    private static String canonicalQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        List<QueryParam> kept = new ArrayList<>();
        for (String segment : rawQuery.split("&")) {
            if (segment.isEmpty()) {
                continue;
            }
            int eq = segment.indexOf('=');
            String key = eq >= 0 ? segment.substring(0, eq) : segment;
            String value = eq >= 0 ? segment.substring(eq + 1) : null;
            String lowerKey = key.toLowerCase(Locale.ROOT);
            if (lowerKey.startsWith("utm_") || TRACKING_PARAMS.contains(lowerKey)) {
                continue;
            }
            kept.add(new QueryParam(key, value));
        }
        if (kept.isEmpty()) {
            return null;
        }
        kept.sort(Comparator.comparing(QueryParam::key)
                .thenComparing(QueryParam::value, Comparator.nullsFirst(Comparator.naturalOrder())));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) {
                out.append('&');
            }
            QueryParam param = kept.get(i);
            out.append(param.key());
            if (param.value() != null) {
                out.append('=').append(param.value());
            }
        }
        return out.toString();
    }

    private record QueryParam(String key, String value) {}
}
