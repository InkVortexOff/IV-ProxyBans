package ru.inkvortex.proxybans.service;

import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.PlayerBan;

public interface BanEventListener {

    default void onPlayerBan(PlayerBan ban) {
    }

    default void onPlayerUnban(PlayerBan ban, String actor) {
    }

    default void onAddressBan(AddressBan ban) {
    }

    default void onAddressUnban(AddressBan ban, String actor) {
    }
}
