package com.verifiai.common;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

public final class Text {
    private Text() { }

    public static String key(String value) {
        if (value == null) return null;
        return Normalizer.normalize(value, Normalizer.Form.NFKC).strip()
                .replaceAll("(?U)\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static String location(String value) {
        return switch (key(value)) {
            case "bangalore" -> "bengaluru";
            case "gurgaon" -> "gurugram";
            case "bombay" -> "mumbai";
            default -> key(value);
        };
    }

    public static List<String> skills(List<String> values) {
        return values.stream().map(Text::key).map(value -> switch (value) {
            case "springboot", "spring-boot" -> "spring boot";
            case "postgres", "postgres sql" -> "postgresql";
            case "js" -> "javascript";
            default -> value;
        }).distinct().sorted().toList();
    }

    public static String region(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    public static List<String> regions(List<String> values) {
        return values == null ? null : values.stream().map(Text::region).distinct().sorted().toList();
    }
}
