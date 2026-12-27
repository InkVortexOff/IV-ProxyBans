package ru.inkvortex.proxybans.gui;

import net.kyori.adventure.text.Component;

import java.util.List;

public record SlotData(String icon, int amount, Component display, List<Component> lore,
                       String headName, String headUuid) {

    public static final SlotData EMPTY = new SlotData("", 0, null, List.of(), null, null);

    public SlotData {
        lore = lore == null ? List.of() : List.copyOf(lore);
    }

    public boolean empty() {
        return amount <= 0 || icon == null || icon.isBlank();
    }
}
