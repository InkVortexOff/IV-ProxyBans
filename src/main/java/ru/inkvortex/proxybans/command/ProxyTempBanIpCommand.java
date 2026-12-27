package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.service.OperationResult;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.util.List;
import java.util.OptionalLong;

public final class ProxyTempBanIpCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyTempBanIpCommand(BanService banService, PluginState state) {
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
        if (args.length < 2) {
            messages.send(source, "proxytempbanip-usage");
            return;
        }
        OptionalLong duration = DurationUtil.parse(args[1]);
        if (duration.isEmpty()) {
            messages.send(source, "invalid-duration", "duration", args[1]);
            return;
        }
        String reason = CommandUtil.joinReason(args, 2, state.defaultReason(), state.maxReasonLength());
        String actor = CommandUtil.actorName(source, state.consoleName());
        OperationResult<AddressBan> result = banService.tempBanAddress(args[0], duration.getAsLong(), reason, actor);
        switch (result.status()) {
            case SUCCESS -> messages.send(source, "address-temp-banned",
                    "ip", result.entry().address(),
                    "reason", result.entry().reason(),
                    "duration", DurationUtil.formatDuration(duration.getAsLong()),
                    "until", DurationUtil.formatDateTime(result.entry().expiresAt())
            );
            case ALREADY_EXISTS -> messages.send(source, "address-already-banned",
                    "ip", result.entry().address(),
                    "reason", result.entry().reason()
            );
            case INVALID -> messages.send(source, "invalid-address", "ip", args[0]);
            case STORAGE_ERROR -> messages.send(source, "storage-error");
            case NOT_FOUND -> messages.send(source, "address-not-banned", "ip", args[0]);
            case IMMUNE -> messages.send(source, "address-not-banned", "ip", args[0]);
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (!canUse(invocation.source())) {
            return List.of();
        }
        String[] args = invocation.arguments();
        if (args.length == 1) {
            return CommandUtil.filterByPrefix(banService.onlineAddresses(), args[0]);
        }
        if (args.length == 2) {
            return CommandUtil.filterByPrefix(CommandUtil.durationSuggestions(), args[1]);
        }
        return List.of();
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYTEMPBANIP);
    }
}
