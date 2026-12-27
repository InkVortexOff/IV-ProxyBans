package ru.inkvortex.proxybans.listener;

import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import net.kyori.adventure.text.Component;
import ru.inkvortex.proxybans.service.BanService;

import java.util.Optional;

public final class BanListener {

    private final BanService banService;

    public BanListener(BanService banService) {
        this.banService = banService;
    }

    @Subscribe
    public void onLogin(LoginEvent event) {
        banService.recordLogin(event.getPlayer());
        Optional<Component> denial = banService.denialFor(event.getPlayer());
        if (denial.isPresent()) {
            event.setResult(ResultedEvent.ComponentResult.denied(denial.get()));
        }
    }

    @Subscribe
    public void onChooseInitialServer(PlayerChooseInitialServerEvent event) {
        Optional<Component> denial = banService.denialFor(event.getPlayer());
        if (denial.isPresent()) {
            event.setInitialServer(null);
            event.setReason(denial.get());
            event.getPlayer().disconnect(denial.get());
        }
    }

    @Subscribe
    public void onServerPreConnect(ServerPreConnectEvent event) {
        Optional<Component> denial = banService.denialFor(event.getPlayer());
        if (denial.isPresent()) {
            event.setResult(ServerPreConnectEvent.ServerResult.denied());
            event.getPlayer().disconnect(denial.get());
        }
    }
}
