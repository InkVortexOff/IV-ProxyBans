package ru.inkvortex.proxybans.model;

public record AddressBan(String address, String reason, String bannedBy, long bannedAt, long expiresAt) {

    public boolean temporary() {
        return expiresAt > 0L;
    }

    public boolean isExpired(long now) {
        return expiresAt > 0L && now >= expiresAt;
    }
}
