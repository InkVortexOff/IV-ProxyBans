package ru.inkvortex.proxybans.bot;

public record ActionRequest(PendingAction pending, boolean requiresTotp, RemotePanel confirmationPanel) {
}
