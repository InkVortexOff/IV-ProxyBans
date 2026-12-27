package ru.inkvortex.proxybans.menu;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.util.DurationUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public final class BanMenu {

    private static final List<String> SECTIONS = List.of("players", "ip", "temp", "history");

    private final BanService banService;
    private final PluginState state;

    public BanMenu(BanService banService, PluginState state) {
        this.banService = banService;
        this.state = state;
    }

    public static List<String> sections() {
        return SECTIONS;
    }

    public void openMain(CommandSource source) {
        Messages messages = state.messages();
        List<PlayerBan> players = banService.playerBans();
        List<AddressBan> addresses = banService.addressBans();
        List<BanHistoryEntry> history = banService.history();
        int temporary = (int) (players.stream().filter(PlayerBan::temporary).count()
                + addresses.stream().filter(AddressBan::temporary).count());
        source.sendMessage(messages.template("menu.title"));
        source.sendMessage(messages.template(
                "menu.summary",
                "players", String.valueOf(players.size()),
                "ips", String.valueOf(addresses.size()),
                "temp", String.valueOf(temporary),
                "history", String.valueOf(history.size())
        ));
        Component buttons = Component.empty()
                .append(sectionButton(messages, "section-players", String.valueOf(players.size()), "/proxybanmenu players 1"))
                .append(Component.space())
                .append(sectionButton(messages, "section-ip", String.valueOf(addresses.size()), "/proxybanmenu ip 1"))
                .append(Component.space())
                .append(sectionButton(messages, "section-temp", String.valueOf(temporary), "/proxybanmenu temp 1"))
                .append(Component.space())
                .append(sectionButton(messages, "section-history", String.valueOf(history.size()), "/proxybanmenu history 1"));
        source.sendMessage(buttons);
    }

    private Component sectionButton(Messages messages, String key, String count, String command) {
        return messages.template("menu." + key, "count", count)
                .hoverEvent(HoverEvent.showText(messages.template("menu." + key + "-hover")))
                .clickEvent(ClickEvent.runCommand(command));
    }

    public void openSection(CommandSource source, String rawSection, int requestedPage) {
        String section = rawSection == null ? "" : rawSection.trim().toLowerCase(Locale.ROOT);
        switch (section) {
            case "players" -> renderPlayers(source, requestedPage);
            case "ip" -> renderAddresses(source, requestedPage);
            case "temp" -> renderTemporary(source, requestedPage);
            case "history" -> renderHistory(source, requestedPage);
            default -> state.messages().send(source, "menu-usage");
        }
    }

    public int pageCount(String rawSection) {
        String section = rawSection == null ? "" : rawSection.trim().toLowerCase(Locale.ROOT);
        int total = switch (section) {
            case "players" -> banService.playerBans().size();
            case "ip" -> banService.addressBans().size();
            case "temp" -> {
                List<PlayerBan> players = banService.playerBans();
                List<AddressBan> addresses = banService.addressBans();
                yield (int) (players.stream().filter(PlayerBan::temporary).count()
                        + addresses.stream().filter(AddressBan::temporary).count());
            }
            case "history" -> banService.history().size();
            default -> 0;
        };
        return pages(total, state.menuPageSize());
    }

    private int pages(int total, int pageSize) {
        return total <= 0 ? 1 : (total + pageSize - 1) / pageSize;
    }

    private int clampPage(int requested, int pages) {
        return Math.max(1, Math.min(requested, pages));
    }

    private void renderPlayers(CommandSource source, int requestedPage) {
        Messages messages = state.messages();
        List<PlayerBan> bans = banService.playerBans();
        int pageSize = state.menuPageSize();
        int pages = pages(bans.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        source.sendMessage(messages.template("menu.players-title", "page", String.valueOf(page), "pages", String.valueOf(pages)));
        if (bans.isEmpty()) {
            source.sendMessage(messages.template("menu.empty"));
            sendNavigation(source, "players", page, pages, messages);
            return;
        }
        int from = (page - 1) * pageSize;
        int to = Math.min(bans.size(), from + pageSize);
        for (int i = from; i < to; i++) {
            source.sendMessage(buildPlayerLine(bans.get(i), "menu.player-line", messages));
        }
        sendNavigation(source, "players", page, pages, messages);
    }

    private void renderAddresses(CommandSource source, int requestedPage) {
        Messages messages = state.messages();
        List<AddressBan> bans = banService.addressBans();
        int pageSize = state.menuPageSize();
        int pages = pages(bans.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        source.sendMessage(messages.template("menu.ip-title", "page", String.valueOf(page), "pages", String.valueOf(pages)));
        if (bans.isEmpty()) {
            source.sendMessage(messages.template("menu.empty"));
            sendNavigation(source, "ip", page, pages, messages);
            return;
        }
        int from = (page - 1) * pageSize;
        int to = Math.min(bans.size(), from + pageSize);
        for (int i = from; i < to; i++) {
            source.sendMessage(buildAddressLine(bans.get(i), "menu.address-line", messages));
        }
        sendNavigation(source, "ip", page, pages, messages);
    }

    private void renderTemporary(CommandSource source, int requestedPage) {
        Messages messages = state.messages();
        List<TemporaryEntry> entries = new ArrayList<>();
        for (PlayerBan ban : banService.playerBans()) {
            if (ban.temporary()) {
                entries.add(new TemporaryEntry(ban, null));
            }
        }
        for (AddressBan ban : banService.addressBans()) {
            if (ban.temporary()) {
                entries.add(new TemporaryEntry(null, ban));
            }
        }
        entries.sort(Comparator.comparingLong(TemporaryEntry::expiresAt));
        int pageSize = state.menuPageSize();
        int pages = pages(entries.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        source.sendMessage(messages.template("menu.temp-title", "page", String.valueOf(page), "pages", String.valueOf(pages)));
        if (entries.isEmpty()) {
            source.sendMessage(messages.template("menu.empty"));
            sendNavigation(source, "temp", page, pages, messages);
            return;
        }
        int from = (page - 1) * pageSize;
        int to = Math.min(entries.size(), from + pageSize);
        for (int i = from; i < to; i++) {
            TemporaryEntry entry = entries.get(i);
            if (entry.playerBan() != null) {
                source.sendMessage(buildPlayerLine(entry.playerBan(), "menu.temp-player-line", messages));
            } else {
                source.sendMessage(buildAddressLine(entry.addressBan(), "menu.temp-address-line", messages));
            }
        }
        sendNavigation(source, "temp", page, pages, messages);
    }

    private void renderHistory(CommandSource source, int requestedPage) {
        Messages messages = state.messages();
        List<BanHistoryEntry> entries = banService.history();
        int pageSize = state.menuPageSize();
        int pages = pages(entries.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        source.sendMessage(messages.template("menu.history-title", "page", String.valueOf(page), "pages", String.valueOf(pages)));
        if (entries.isEmpty()) {
            source.sendMessage(messages.template("menu.empty"));
            sendNavigation(source, "history", page, pages, messages);
            return;
        }
        int from = (page - 1) * pageSize;
        int to = Math.min(entries.size(), from + pageSize);
        for (int i = from; i < to; i++) {
            source.sendMessage(buildHistoryLine(entries.get(i), messages));
        }
        sendNavigation(source, "history", page, pages, messages);
    }

    private Component buildPlayerLine(PlayerBan ban, String lineKey, Messages messages) {
        String noValue = messages.text("menu.no-value", "—");
        Optional<? extends Player> online = banService.onlinePlayer(ban.name());
        Player onlinePlayer = online.orElse(null);
        boolean temporary = ban.temporary();
        String status = messages.value(temporary ? "info-status-temporary" : "info-status-permanent");
        String until = temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : messages.value("info-until-permanent");
        String remaining = temporary ? DurationUtil.formatRemaining(ban.expiresAt()) : messages.value("info-remaining-permanent");
        String uuid = ban.uuid() == null ? noValue : ban.uuid();
        String onlineText = onlinePlayer != null
                ? messages.text("menu.online-yes", "да")
                : messages.text("menu.online-no", "нет");
        String server = noValue;
        if (onlinePlayer != null) {
            server = onlinePlayer.getCurrentServer()
                    .map(connection -> connection.getServerInfo().getName())
                    .orElse(noValue);
        }
        Component hover = messages.template(
                "menu.player-hover",
                "player", ban.name(),
                "uuid", uuid,
                "online", onlineText,
                "server", server,
                "status", status,
                "reason", ban.reason(),
                "banned_by", ban.bannedBy(),
                "banned_at", DurationUtil.formatDateTime(ban.bannedAt()),
                "until", until,
                "remaining", remaining,
                "history", String.valueOf(banService.playerHistoryCount(ban))
        );
        String command = "/proxybaninfo " + ban.name();
        Component head = createHead(ban.name(), ban.uuid(), onlinePlayer, hover, command, messages);
        Component line = messages.template(
                lineKey,
                "player", ban.name(),
                "reason", ban.reason(),
                "until", until,
                "remaining", remaining,
                "status", status
        ).hoverEvent(HoverEvent.showText(hover)).clickEvent(ClickEvent.runCommand(command));
        return Component.empty().append(head).append(Component.space()).append(line);
    }

    private Component buildAddressLine(AddressBan ban, String lineKey, Messages messages) {
        boolean temporary = ban.temporary();
        String status = messages.value(temporary ? "info-status-temporary" : "info-status-permanent");
        String until = temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : messages.value("info-until-permanent");
        String remaining = temporary ? DurationUtil.formatRemaining(ban.expiresAt()) : messages.value("info-remaining-permanent");
        Component hover = messages.template(
                "menu.address-hover",
                "ip", ban.address(),
                "status", status,
                "reason", ban.reason(),
                "banned_by", ban.bannedBy(),
                "banned_at", DurationUtil.formatDateTime(ban.bannedAt()),
                "until", until,
                "remaining", remaining,
                "history", String.valueOf(banService.addressHistoryCount(ban))
        );
        String command = "/proxybaninfo " + ban.address();
        Component icon = messages.template("menu.ip-icon")
                .hoverEvent(HoverEvent.showText(hover))
                .clickEvent(ClickEvent.runCommand(command));
        Component line = messages.template(
                lineKey,
                "ip", ban.address(),
                "reason", ban.reason(),
                "until", until,
                "remaining", remaining,
                "status", status
        ).hoverEvent(HoverEvent.showText(hover)).clickEvent(ClickEvent.runCommand(command));
        return Component.empty().append(icon).append(Component.space()).append(line);
    }

    private Component buildHistoryLine(BanHistoryEntry entry, Messages messages) {
        String actionLabel = historyAction(messages, entry.action());
        String duration = entry.durationMillis() > 0L
                ? DurationUtil.formatDuration(entry.durationMillis())
                : messages.text("menu.no-value", "—");
        String date = DurationUtil.formatDateTime(entry.timestamp());
        Component hover = messages.template(
                "menu.history-hover",
                "target", entry.target(),
                "action", actionLabel,
                "date", date,
                "reason", entry.reason(),
                "actor", entry.actor(),
                "duration", duration
        );
        String command = "/proxybanhistory " + entry.target();
        Component line = messages.template(
                "menu.history-line",
                "date", date,
                "action", actionLabel,
                "target", entry.target(),
                "reason", entry.reason(),
                "actor", entry.actor(),
                "duration", duration
        ).hoverEvent(HoverEvent.showText(hover)).clickEvent(ClickEvent.runCommand(command));
        Component icon;
        if (BanHistoryEntry.TYPE_PLAYER.equals(entry.type())) {
            Player online = banService.onlinePlayer(entry.target()).orElse(null);
            icon = createHead(entry.target(), entry.uuid(), online, hover, command, messages);
        } else {
            icon = messages.template("menu.ip-icon")
                    .hoverEvent(HoverEvent.showText(hover))
                    .clickEvent(ClickEvent.runCommand(command));
        }
        return Component.empty().append(icon).append(Component.space()).append(line);
    }

    private String historyAction(Messages messages, String action) {
        if (action == null) {
            return "";
        }
        return messages.value("history-action-" + action.toLowerCase(Locale.ROOT));
    }

    private Component createHead(String name, String uuidString, Player online, Component hover, String command, Messages messages) {
        Component fallback = messages.template("menu.head-fallback")
                .hoverEvent(HoverEvent.showText(hover))
                .clickEvent(ClickEvent.runCommand(command));
        try {
            PlayerHeadObjectContents.Builder builder;
            if (online != null) {
                builder = ObjectContents.playerHead();
                if (name != null && !name.isBlank() && PlayerHeadObjectContents.isValidName(name)) {
                    builder.name(name);
                }
                builder.id(online.getUniqueId());
                online.applySkinToPlayerHeadContents(builder);
            } else {
                UUID uuid = parseUuid(uuidString);
                if (uuid != null) {
                    builder = ObjectContents.playerHead(uuid).toBuilder();
                    if (name != null && !name.isBlank() && PlayerHeadObjectContents.isValidName(name)) {
                        builder.name(name);
                    }
                } else {
                    if (name == null || name.isBlank() || !PlayerHeadObjectContents.isValidName(name)) {
                        return fallback;
                    }
                    builder = ObjectContents.playerHead(name).toBuilder();
                }
            }
            Component head = Component.object(builder.build()).fallback(messages.template("menu.head-fallback"));
            return head.hoverEvent(HoverEvent.showText(hover)).clickEvent(ClickEvent.runCommand(command));
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void sendNavigation(CommandSource source, String section, int page, int pages, Messages messages) {
        Component navigation = Component.empty();
        boolean hasPrevious = false;
        if (page > 1) {
            navigation = navigation.append(navigationButton(messages, "menu.prev", "/proxybanmenu " + section + " " + (page - 1)));
            hasPrevious = true;
        }
        if (page < pages) {
            if (hasPrevious) {
                navigation = navigation.append(Component.space());
            }
            navigation = navigation.append(navigationButton(messages, "menu.next", "/proxybanmenu " + section + " " + (page + 1)));
            hasPrevious = true;
        }
        if (hasPrevious) {
            navigation = navigation.append(Component.space());
        }
        navigation = navigation.append(navigationButton(messages, "menu.back", "/proxybanmenu"));
        source.sendMessage(navigation);
    }

    private Component navigationButton(Messages messages, String key, String command) {
        return messages.template(key)
                .hoverEvent(HoverEvent.showText(messages.template("menu.nav-hover")))
                .clickEvent(ClickEvent.runCommand(command));
    }

    private record TemporaryEntry(PlayerBan playerBan, AddressBan addressBan) {

        private long expiresAt() {
            return playerBan != null ? playerBan.expiresAt() : addressBan.expiresAt();
        }
    }
}
