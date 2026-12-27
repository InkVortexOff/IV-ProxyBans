package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.util.List;
import java.util.Optional;

public final class ProxyBanCheckCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyBanCheckCommand(BanService banService, PluginState state) {
        this.banService = banService;
        this.state = state;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!canUse(source)) {
            state.messages().send(source, "no-permission");
            return;
        }
        Messages messages = state.messages();
        String[] args = invocation.arguments();
        if (args.length == 0) {
            messages.send(source, "check-usage");
            return;
        }
        String target = args[0];
        String address = AddressUtil.normalize(target);
        if (address != null) {
            Optional<AddressBan> ban = banService.findAddressBan(address);
            if (ban.isPresent()) {
                AddressBan value = ban.get();
                sendBanned(source, messages, messages.value("info-type-address"), value.address(),
                        value.reason(), value.temporary(), value.expiresAt());
            } else {
                messages.send(source, "check-not-banned", "target", address);
            }
            return;
        }
        if (!CommandUtil.isValidNickname(target)) {
            messages.send(source, "info-invalid-target", "target", target);
            return;
        }
        Optional<PlayerBan> playerBan = banService.findPlayerBan(target);
        if (playerBan.isPresent()) {
            PlayerBan value = playerBan.get();
            sendBanned(source, messages, messages.value("info-type-player"), value.name(),
                    value.reason(), value.temporary(), value.expiresAt());
            return;
        }
        Optional<AddressBan> addressBan = banService.findAddressBanForPlayer(target);
        if (addressBan.isPresent()) {
            AddressBan value = addressBan.get();
            sendBanned(source, messages, messages.value("info-type-address"), target + " (" + value.address() + ")",
                    value.reason(), value.temporary(), value.expiresAt());
            return;
        }
        messages.send(source, "check-not-banned", "target", target);
    }

    private void sendBanned(CommandSource source, Messages messages, String type, String target,
                            String reason, boolean temporary, long expiresAt) {
        messages.send(source, "check-banned",
                "type", type,
                "target", target,
                "reason", reason,
                "until", temporary ? DurationUtil.formatDateTime(expiresAt) : messages.value("info-until-permanent"),
                "remaining", temporary ? DurationUtil.formatRemaining(expiresAt) : messages.value("info-remaining-permanent")
        );
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (!canUse(invocation.source())) {
            return List.of();
        }
        String[] args = invocation.arguments();
        if (args.length != 1) {
            return List.of();
        }
        return CommandUtil.filterByPrefix(banService.suggestionTargets(), args[0]);
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBANCHECK);
    }
}
