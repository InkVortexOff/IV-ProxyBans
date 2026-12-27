package ru.inkvortex.proxybans.util;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;

import java.util.List;
import java.util.Locale;

public final class CommandUtil {

    private static final int MAX_NICKNAME_LENGTH = 32;
    private static final List<String> DURATION_SUGGESTIONS = List.of("30m", "1h", "6h", "1d", "7d", "30d");

    private CommandUtil() {
    }

    public static String joinReason(String[] args, int fromIndex, String defaultReason, int maxLength) {
        if (args == null || args.length <= fromIndex) {
            return defaultReason;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = fromIndex; i < args.length; i++) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(args[i]);
        }
        String cleaned = builder.toString()
                .replaceAll("\\p{Cntrl}+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) {
            return defaultReason;
        }
        if (cleaned.length() <= maxLength) {
            return cleaned;
        }
        return cleaned.substring(0, maxLength).trim();
    }

    public static boolean isValidNickname(String name) {
        if (name == null) {
            return false;
        }
        String value = name.trim();
        if (value.isEmpty() || value.length() > MAX_NICKNAME_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            boolean allowed = Character.isLetterOrDigit(codePoint)
                    || codePoint == '_'
                    || codePoint == '.'
                    || codePoint == '*'
                    || codePoint == '-';
            if (!allowed) {
                return false;
            }
            i += Character.charCount(codePoint);
        }
        return true;
    }

    public static String actorName(CommandSource source, String consoleName) {
        if (source instanceof Player player) {
            return player.getUsername();
        }
        return consoleName;
    }

    public static List<String> filterByPrefix(List<String> values, String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return values;
        }
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream()
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }

    public static List<String> durationSuggestions() {
        return DURATION_SUGGESTIONS;
    }
}
