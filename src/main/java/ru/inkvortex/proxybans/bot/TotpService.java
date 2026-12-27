package ru.inkvortex.proxybans.bot;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Locale;

public final class TotpService {

    private static final int TIME_STEP_SECONDS = 30;
    private static final int DIGITS = 6;
    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private TotpService() {
    }

    public static boolean isConfigured(String secret) {
        byte[] key = decodeBase32(secret);
        return key != null && key.length > 0;
    }

    public static String generate(String secret, long timeMillis) {
        byte[] key = decodeBase32(secret);
        if (key == null || key.length == 0) {
            return null;
        }
        return generateCode(key, timeMillis / 1000L / TIME_STEP_SECONDS);
    }

    public static boolean verify(String secret, String code, long timeMillis) {
        byte[] key = decodeBase32(secret);
        if (key == null || key.length == 0 || code == null) {
            return false;
        }
        String normalized = code.trim().replace(" ", "");
        if (normalized.length() != DIGITS) {
            return false;
        }
        for (int i = 0; i < normalized.length(); i++) {
            if (!Character.isDigit(normalized.charAt(i))) {
                return false;
            }
        }
        long counter = timeMillis / 1000L / TIME_STEP_SECONDS;
        byte[] expected = normalized.getBytes(StandardCharsets.UTF_8);
        for (long offset = -1L; offset <= 1L; offset++) {
            String candidate = generateCode(key, counter + offset);
            if (candidate != null && MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), expected)) {
                return true;
            }
        }
        return false;
    }

    private static String generateCode(byte[] key, long counter) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % 1_000_000;
            return String.format(Locale.ROOT, "%06d", otp);
        } catch (GeneralSecurityException e) {
            return null;
        }
    }

    private static byte[] decodeBase32(String secret) {
        if (secret == null) {
            return null;
        }
        String cleaned = secret.replace(" ", "")
                .replace("-", "")
                .replace("=", "")
                .toUpperCase(Locale.ROOT);
        if (cleaned.isEmpty()) {
            return null;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int buffer = 0;
        int bitsLeft = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            int value = BASE32_ALPHABET.indexOf(cleaned.charAt(i));
            if (value < 0) {
                return null;
            }
            buffer = (buffer << 5) | value;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                output.write((buffer >> bitsLeft) & 0xFF);
            }
        }
        return output.toByteArray();
    }
}
