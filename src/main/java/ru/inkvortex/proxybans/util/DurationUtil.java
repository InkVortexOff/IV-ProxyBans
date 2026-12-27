package ru.inkvortex.proxybans.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.OptionalLong;

public final class DurationUtil {

    private static final long SECOND_MILLIS = 1_000L;
    private static final long MINUTE_MILLIS = 60L * SECOND_MILLIS;
    private static final long HOUR_MILLIS = 60L * MINUTE_MILLIS;
    private static final long DAY_MILLIS = 24L * HOUR_MILLIS;
    private static final long WEEK_MILLIS = 7L * DAY_MILLIS;
    private static final long YEAR_MILLIS = 365L * DAY_MILLIS;
    private static final long MAX_DURATION_MILLIS = 10L * YEAR_MILLIS;
    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private DurationUtil() {
    }

    public static OptionalLong parse(String input) {
        if (input == null) {
            return OptionalLong.empty();
        }
        String value = input.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return OptionalLong.empty();
        }
        long total = 0L;
        int index = 0;
        int length = value.length();
        while (index < length) {
            int numberStart = index;
            while (index < length && Character.isDigit(value.charAt(index))) {
                index++;
            }
            if (index == numberStart || index >= length) {
                return OptionalLong.empty();
            }
            long amount;
            try {
                amount = Long.parseLong(value.substring(numberStart, index));
            } catch (NumberFormatException e) {
                return OptionalLong.empty();
            }
            if (amount <= 0L) {
                return OptionalLong.empty();
            }
            int unitStart = index;
            while (index < length && !Character.isDigit(value.charAt(index))) {
                index++;
            }
            String unit = value.substring(unitStart, index);
            long multiplier = unitMillis(unit);
            if (multiplier <= 0L) {
                return OptionalLong.empty();
            }
            try {
                long segment = Math.multiplyExact(amount, multiplier);
                total = Math.addExact(total, segment);
            } catch (ArithmeticException e) {
                return OptionalLong.empty();
            }
            if (total > MAX_DURATION_MILLIS) {
                return OptionalLong.empty();
            }
        }
        return total <= 0L ? OptionalLong.empty() : OptionalLong.of(total);
    }

    private static long unitMillis(String unit) {
        return switch (unit) {
            case "s", "с" -> SECOND_MILLIS;
            case "m", "м" -> MINUTE_MILLIS;
            case "h", "ч" -> HOUR_MILLIS;
            case "d", "д" -> DAY_MILLIS;
            case "w", "н" -> WEEK_MILLIS;
            case "y", "г" -> YEAR_MILLIS;
            default -> -1L;
        };
    }

    public static String formatDuration(long millis) {
        return formatSeconds(Math.max(0L, millis) / 1_000L);
    }

    public static String formatDateTime(long epochMillis) {
        return DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String formatRemaining(long expiresAt) {
        long remaining = expiresAt - System.currentTimeMillis();
        if (remaining <= 0L) {
            return formatSeconds(0L);
        }
        long seconds = remaining / 1_000L;
        if (remaining % 1_000L != 0L) {
            seconds++;
        }
        return formatSeconds(seconds);
    }

    private static String formatSeconds(long totalSeconds) {
        if (totalSeconds <= 0L) {
            return "0 секунд";
        }
        long days = totalSeconds / 86_400L;
        totalSeconds %= 86_400L;
        long hours = totalSeconds / 3_600L;
        totalSeconds %= 3_600L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        StringBuilder builder = new StringBuilder();
        appendPart(builder, days, "день", "дня", "дней");
        appendPart(builder, hours, "час", "часа", "часов");
        appendPart(builder, minutes, "минута", "минуты", "минут");
        appendPart(builder, seconds, "секунда", "секунды", "секунд");
        return builder.toString();
    }

    private static void appendPart(StringBuilder builder, long value, String one, String few, String many) {
        if (value <= 0L) {
            return;
        }
        if (builder.length() > 0) {
            builder.append(' ');
        }
        builder.append(value).append(' ').append(plural(value, one, few, many));
    }

    private static String plural(long value, String one, String few, String many) {
        long mod100 = value % 100L;
        long mod10 = value % 10L;
        if (mod100 >= 11L && mod100 <= 14L) {
            return many;
        }
        if (mod10 == 1L) {
            return one;
        }
        if (mod10 >= 2L && mod10 <= 4L) {
            return few;
        }
        return many;
    }
}
