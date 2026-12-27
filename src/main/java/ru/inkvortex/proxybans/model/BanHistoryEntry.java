package ru.inkvortex.proxybans.model;

public record BanHistoryEntry(
        String type,
        String action,
        String target,
        String uuid,
        String reason,
        String actor,
        long timestamp,
        long durationMillis
) {

    public static final String TYPE_PLAYER = "player";
    public static final String TYPE_ADDRESS = "address";
    public static final String ACTION_BAN = "ban";
    public static final String ACTION_TEMPBAN = "tempban";
    public static final String ACTION_UNBAN = "unban";
    public static final String ACTION_EXPIRE = "expire";
    public static final String ACTOR_SYSTEM = "SYSTEM";
}
