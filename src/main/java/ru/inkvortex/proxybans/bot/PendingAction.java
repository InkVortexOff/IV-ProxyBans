package ru.inkvortex.proxybans.bot;

public record PendingAction(
        String id,
        RemoteAction action,
        String actorName,
        String platform,
        long chatId,
        long userId,
        String backSection,
        int backPage,
        long createdAt
) {
}
