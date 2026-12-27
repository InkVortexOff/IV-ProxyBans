package ru.inkvortex.proxybans.util;

import com.google.common.net.InetAddresses;

import java.net.InetAddress;
import java.net.InetSocketAddress;

public final class AddressUtil {

    private AddressUtil() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > 2 && value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        int zoneIndex = value.indexOf('%');
        if (zoneIndex >= 0) {
            value = value.substring(0, zoneIndex);
        }
        try {
            InetAddress address = InetAddresses.forString(value);
            return InetAddresses.toAddrString(address);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String normalize(InetSocketAddress address) {
        if (address == null) {
            return null;
        }
        InetAddress resolved = address.getAddress();
        if (resolved != null) {
            return normalize(resolved.getHostAddress());
        }
        return normalize(address.getHostString());
    }
}
