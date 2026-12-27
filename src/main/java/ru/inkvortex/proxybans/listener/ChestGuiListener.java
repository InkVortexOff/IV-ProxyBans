package ru.inkvortex.proxybans.listener;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import ru.inkvortex.proxybans.gui.ChestGuiService;

public final class ChestGuiListener {

    private final ChestGuiService chestGui;

    public ChestGuiListener(ChestGuiService chestGui) {
        this.chestGui = chestGui;
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        chestGui.clearPlayer(event.getPlayer().getUniqueId());
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        chestGui.clearPlayer(event.getPlayer().getUniqueId());
    }
}
