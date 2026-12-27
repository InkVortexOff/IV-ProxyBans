package ru.inkvortex.proxybans.bot;

public record RemoteAction(Type type, String target, long durationMillis, String reason) {

    public static RemoteAction unbanPlayer(String target) {
        return new RemoteAction(Type.UNBAN_PLAYER, target, 0L, "");
    }

    public static RemoteAction unbanAddress(String target) {
        return new RemoteAction(Type.UNBAN_ADDRESS, target, 0L, "");
    }

    public static RemoteAction banPlayer(String target, long durationMillis, String reason) {
        return new RemoteAction(durationMillis > 0L ? Type.TEMP_BAN_PLAYER : Type.BAN_PLAYER, target, durationMillis, reason);
    }

    public static RemoteAction banAddress(String target, long durationMillis, String reason) {
        return new RemoteAction(durationMillis > 0L ? Type.TEMP_BAN_ADDRESS : Type.BAN_ADDRESS, target, durationMillis, reason);
    }

    public enum Type {
        BAN_PLAYER,
        TEMP_BAN_PLAYER,
        BAN_ADDRESS,
        TEMP_BAN_ADDRESS,
        UNBAN_PLAYER,
        UNBAN_ADDRESS
    }
}
