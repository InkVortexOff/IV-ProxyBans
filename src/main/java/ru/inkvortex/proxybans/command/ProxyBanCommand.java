package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.service.OperationResult;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.util.List;

public final class ProxyBanCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyBanCommand(BanService banService, PluginState state) {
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
            messages.send(source, "proxyban-usage");
            return;
        }
        String reason = CommandUtil.joinReason(args, 1, state.defaultReason(), state.maxReasonLength());
        String actor = CommandUtil.actorName(source, state.consoleName());
        OperationResult<PlayerBan> result = banService.banPlayer(args[0], reason, actor);
        switch (result.status()) {
            case SUCCESS -> messages.send(source, "player-banned",
                    "player", result.entry().name(),
                    "reason", result.entry().reason()
            );
            case ALREADY_EXISTS -> messages.send(source, "player-already-banned",
                    "player", result.entry().name(),
                    "reason", result.entry().reason()
            );
            case INVALID -> messages.send(source, "invalid-player", "player", args[0]);
            case IMMUNE -> messages.send(source, "player-immune", "player", args[0]);
            case STORAGE_ERROR -> messages.send(source, "storage-error");
            case NOT_FOUND -> messages.send(source, "player-not-banned", "player", args[0]);
        }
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
        return CommandUtil.filterByPrefix(banService.onlinePlayerNames(), args[0]);
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBAN);
    }
}
