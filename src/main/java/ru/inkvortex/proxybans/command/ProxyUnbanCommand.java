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

public final class ProxyUnbanCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyUnbanCommand(BanService banService, PluginState state) {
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
            messages.send(source, "proxyunban-usage");
            return;
        }
        String actor = CommandUtil.actorName(source, state.consoleName());
        OperationResult<PlayerBan> result = banService.unbanPlayer(args[0], actor);
        switch (result.status()) {
            case SUCCESS -> messages.send(source, "player-unbanned", "player", result.entry().name());
            case NOT_FOUND, ALREADY_EXISTS -> messages.send(source, "player-not-banned", "player", args[0]);
            case INVALID -> messages.send(source, "invalid-player", "player", args[0]);
            case STORAGE_ERROR -> messages.send(source, "storage-error");
            case IMMUNE -> messages.send(source, "player-not-banned", "player", args[0]);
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
        return CommandUtil.filterByPrefix(banService.bannedPlayerNames(), args[0]);
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYUNBAN);
    }
}
