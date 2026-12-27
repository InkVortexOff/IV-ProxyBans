package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.util.List;
import java.util.Locale;

public final class ProxyBanHistoryCommand implements SimpleCommand {

    private final BanService banService;
    private final PluginState state;

    public ProxyBanHistoryCommand(BanService banService, PluginState state) {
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
            messages.send(source, "history-usage");
            return;
        }
        String target = args[0];
        List<BanHistoryEntry> entries;
        String displayTarget;
        String address = AddressUtil.normalize(target);
        if (address != null) {
            entries = banService.addressHistory(address);
            displayTarget = address;
        } else if (CommandUtil.isValidNickname(target)) {
            entries = banService.playerHistory(target);
            displayTarget = target;
        } else {
            messages.send(source, "info-invalid-target", "target", target);
            return;
        }
        messages.send(source, "history-header", "target", displayTarget);
        if (entries.isEmpty()) {
            messages.send(source, "history-empty", "target", displayTarget);
            return;
        }
        int limit = state.historyLimit();
        int shown = Math.min(limit, entries.size());
        for (int i = 0; i < shown; i++) {
            sendHistoryLine(source, messages, entries.get(i));
        }
        if (entries.size() > shown) {
            messages.send(source, "history-more",
                    "shown", String.valueOf(shown),
                    "total", String.valueOf(entries.size())
            );
        }
    }

    private void sendHistoryLine(CommandSource source, Messages messages, BanHistoryEntry entry) {
        String action = entry.action() == null ? "" : entry.action().toLowerCase(Locale.ROOT);
        String actionLabel = messages.value("history-action-" + action);
        String templateKey = switch (action) {
            case BanHistoryEntry.ACTION_BAN -> "history-entry-ban";
            case BanHistoryEntry.ACTION_TEMPBAN -> "history-entry-tempban";
            case BanHistoryEntry.ACTION_UNBAN -> "history-entry-unban";
            case BanHistoryEntry.ACTION_EXPIRE -> "history-entry-expire";
            default -> "history-entry-unban";
        };
        messages.send(source, templateKey,
                "date", DurationUtil.formatDateTime(entry.timestamp()),
                "action", actionLabel,
                "target", entry.target(),
                "reason", entry.reason(),
                "actor", entry.actor(),
                "duration", entry.durationMillis() > 0L
                        ? DurationUtil.formatDuration(entry.durationMillis())
                        : messages.value("info-no-value")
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
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBANHISTORY);
    }
}
