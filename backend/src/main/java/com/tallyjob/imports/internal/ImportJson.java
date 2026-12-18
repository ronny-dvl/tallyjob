package com.tallyjob.imports.internal;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeSet;

/** Lossless numeric parsing and Tallyjob canonical JSON v1 (not RFC 8785). */
public final class ImportJson {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_ITEMS = 500;
    public static final int MAX_DEPTH = 128;
    public static final int MAX_NUMBER_LENGTH = 100_000;
    private static final ObjectMapper MAPPER = mapper();

    private ImportJson() {}

    public static ObjectMapper mapper() {
        var factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(MAX_DEPTH)
                        .maxNumberLength(MAX_NUMBER_LENGTH).build()).build();
        return JsonMapper.builder(factory)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    }

    public static JsonNode parse(byte[] bytes) throws IOException {
        JsonNode root = MAPPER.readTree(bytes);
        if (root == null || root.isMissingNode()) throw new IOException("Empty JSON document");
        return root;
    }

    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public static String effectKey(ContractType type, String version, JsonNode node) {
        var framed = MAPPER.createArrayNode().add("TALLYJOB_CANONICAL_V1").add(type.name());
        if (version == null) framed.addNull(); else framed.add(version);
        framed.add(node);
        return hash(canonical(framed).getBytes(StandardCharsets.UTF_8));
    }

    public static String canonical(JsonNode node) {
        StringBuilder output = new StringBuilder();
        append(node, output);
        return output.toString();
    }

    private static void append(JsonNode node, StringBuilder output) {
        if (node.isObject()) {
            output.append('{');
            TreeSet<String> names = new TreeSet<>();
            node.fieldNames().forEachRemaining(names::add);
            boolean first = true;
            for (String name : names) {
                if (!first) output.append(',');
                first = false;
                output.append(quoted(name)).append(':');
                append(node.get(name), output);
            }
            output.append('}');
        } else if (node.isArray()) {
            output.append('[');
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) output.append(',');
                append(node.get(i), output);
            }
            output.append(']');
        } else if (node.isNumber()) {
            BigDecimal value = node.decimalValue();
            output.append(value.signum() == 0 ? "0" : value.stripTrailingZeros().toString());
        } else if (node.isTextual()) output.append(quoted(node.textValue()));
        else output.append(node.toString());
    }

    private static String quoted(String value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (IOException impossible) { throw new IllegalStateException(impossible); }
    }

    /** JSONB cannot represent NUL, unpaired surrogates or numbers beyond PostgreSQL numeric bounds. */
    public static boolean fitsJsonb(JsonNode node) {
        if (node.isTextual() && !validText(node.textValue())) return false;
        if (node.isNumber()) {
            BigDecimal number = node.decimalValue();
            if ((long) number.precision() - number.scale() > 131072 || number.scale() > 16383) return false;
        }
        if (node.isObject()) {
            var names = node.fieldNames();
            while (names.hasNext()) if (!validText(names.next())) return false;
        }
        for (JsonNode child : node) if (!fitsJsonb(child)) return false;
        return true;
    }

    private static boolean validText(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == 0 || Character.isLowSurrogate(c)) return false;
            if (Character.isHighSurrogate(c)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
            }
        }
        return true;
    }
}
