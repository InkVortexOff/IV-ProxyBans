package ru.inkvortex.proxybans.bot;

import java.util.List;

public record RemotePanel(String text, List<List<Button>> rows) {

    public RemotePanel {
        rows = rows == null ? List.of() : rows.stream().map(List::copyOf).toList();
    }

    public record Button(String label, String callbackData) {
    }
}
