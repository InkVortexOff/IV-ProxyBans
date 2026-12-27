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

public final class ProxyBanInfoCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyBanInfoCommand(BanService banService, PluginState state) {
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
            messages.send(source, "info-usage");
            return;
        }
        String target = args[0];
        String address = AddressUtil.normalize(target);
        if (address != null) {
            Optional<AddressBan> ban = banService.findAddressBan(address);
            if (ban.isEmpty()) {
                messages.send(source, "info-not-found", "target", address);
                return;
            }
            sendAddressCard(source, messages, ban.get());
            return;
        }
        if (!CommandUtil.isValidNickname(target)) {
            messages.send(source, "info-invalid-target", "target", target);
            return;
        }
        Optional<PlayerBan> ban = banService.findPlayerBan(target);
        if (ban.isEmpty()) {
            messages.send(source, "info-not-found", "target", target);
            return;
        }
        sendPlayerCard(source, messages, ban.get());
    }

    private void sendPlayerCard(CommandSource source, Messages messages, PlayerBan ban) {
        boolean temporary = ban.temporary();
        messages.send(source, "info-header");
        messages.send(source, "info-target",
                "target", ban.name(),
                "type", messages.value("info-type-player")
        );
        messages.send(source, "info-uuid",
                "uuid", ban.uuid() == null ? messages.value("info-no-value") : ban.uuid()
        );
        messages.send(source, "info-reason", "reason", ban.reason());
        messages.send(source, "info-banned-by", "banned_by", ban.bannedBy());
        messages.send(source, "info-banned-at", "banned_at", DurationUtil.formatDateTime(ban.bannedAt()));
        messages.send(source, "info-status",
                "status", messages.value(temporary ? "info-status-temporary" : "info-status-permanent")
        );
        messages.send(source, "info-until",
                "until", temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : messages.value("info-until-permanent")
        );
        messages.send(source, "info-remaining",
                "remaining", temporary ? DurationUtil.formatRemaining(ban.expiresAt()) : messages.value("info-remaining-permanent")
        );
        messages.send(source, "info-history", "count", String.valueOf(banService.playerHistoryCount(ban)));
    }

    private void sendAddressCard(CommandSource source, Messages messages, AddressBan ban) {
        boolean temporary = ban.temporary();
        messages.send(source, "info-header");
        messages.send(source, "info-target",
                "target", ban.address(),
                "type", messages.value("info-type-address")
        );
        messages.send(source, "info-uuid", "uuid", messages.value("info-no-value"));
        messages.send(source, "info-reason", "reason", ban.reason());
        messages.send(source, "info-banned-by", "banned_by", ban.bannedBy());
        messages.send(source, "info-banned-at", "banned_at", DurationUtil.formatDateTime(ban.bannedAt()));
        messages.send(source, "info-status",
                "status", messages.value(temporary ? "info-status-temporary" : "info-status-permanent")
        );
        messages.send(source, "info-until",
                "until", temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : messages.value("info-until-permanent")
        );
        messages.send(source, "info-remaining",
                "remaining", temporary ? DurationUtil.formatRemaining(ban.expiresAt()) : messages.value("info-remaining-permanent")
        );
        messages.send(source, "info-history", "count", String.valueOf(banService.addressHistoryCount(ban)));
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
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBANINFO);
    }
}
