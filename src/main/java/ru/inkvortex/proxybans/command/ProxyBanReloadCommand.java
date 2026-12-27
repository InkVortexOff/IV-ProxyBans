package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.io.IOException;

public final class ProxyBanReloadCommand implements SimpleCommand {

    private final PluginState state;
    private final Logger logger;

    public ProxyBanReloadCommand(PluginState state, Logger logger) {
        this.state = state;
        this.logger = logger;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!canUse(source)) {
            state.messages().send(source, "no-permission");
            return;
        }
        String actor = CommandUtil.actorName(source, state.consoleName());
        try {
            state.reload();
            state.messages().send(source, "reload-success");
            logger.info("Конфигурация IV-ProxyBans перезагружена. Администратор: {}", actor);
        } catch (IOException | IllegalArgumentException e) {
            logger.error("Не удалось перезагрузить конфигурацию IV-ProxyBans", e);
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            state.messages().send(source, "reload-failed", "error", error);
        }
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBANRELOAD);
    }
}
