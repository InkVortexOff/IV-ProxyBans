package ru.inkvortex.proxybans.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.bot.RemoteAction;
import ru.inkvortex.proxybans.bot.RemoteControlService;
import ru.inkvortex.proxybans.bot.RemoteResult;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.model.PlayerProfile;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class ChestMenuService {

    private static final int CONTENT_SLOTS = 45;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final BanService banService;
    private final RemoteControlService control;
    private final PluginState state;
    private final Logger logger;

    public ChestMenuService(BanService banService, RemoteControlService control, PluginState state, Logger logger) {
        this.banService = banService;
        this.control = control;
        this.state = state;
        this.logger = logger;
    }

    public boolean chestEnabled() {
        return state.config().chestMenuEnabled();
    }

    public JsonObject handleAction(Player player, String rawAction) {
        String action = rawAction == null ? "" : rawAction.trim();
        if (action.isEmpty()) {
            return null;
        }
        if (!canUse(player)) {
            state.messages().send(player, "no-permission");
            return null;
        }
        return buildActionPanel(action, player);
    }

    private JsonObject buildActionPanel(String action, Player player) {
        if ("main".equals(action)) {
            return buildMainPanel();
        }
        if (action.startsWith("section:")) {
            String[] parts = action.split(":", 3);
            return buildSectionPanel(parts.length >= 2 ? parts[1] : "players",
                    parts.length >= 3 ? parseInt(parts[2], 1) : 1);
        }
        if (action.startsWith("info:")) {
            String[] parts = action.split(":", 3);
            if (parts.length < 3) {
                return buildMainPanel();
            }
            return buildInfoPanel(parts[1], RemoteControlService.decodeTarget(parts[2]));
        }
        if (action.startsWith("hist:")) {
            String[] parts = action.split(":", 4);
            if (parts.length < 4) {
                return buildMainPanel();
            }
            return buildHistoryPanel(parts[1], RemoteControlService.decodeTarget(parts[2]), parseInt(parts[3], 1));
        }
        if (action.startsWith("unban:")) {
            String[] parts = action.split(":", 3);
            if (parts.length < 3) {
                return buildMainPanel();
            }
            return buildConfirmPanel(parts[1], RemoteControlService.decodeTarget(parts[2]));
        }
        if (action.startsWith("do-unban:")) {
            String[] parts = action.split(":", 3);
            if (parts.length < 3) {
                return buildMainPanel();
            }
            return executeUnban(parts[1], RemoteControlService.decodeTarget(parts[2]), player);
        }
        return buildMainPanel();
    }

    public JsonObject buildMainPanel() {
        List<PlayerBan> playerBans = banService.playerBans();
        List<AddressBan> addressBans = banService.addressBans();
        int temporary = (int) (playerBans.stream().filter(PlayerBan::temporary).count()
                + addressBans.stream().filter(AddressBan::temporary).count());
        int history = banService.history().size();
        List<ChestItem> items = new ArrayList<>();
        items.add(item(20, "PLAYER_HEAD", legacy("chest.main-players", "count", String.valueOf(playerBans.size())),
                lore("chest.main-players-lore", "count", String.valueOf(playerBans.size())), "section:players:1", null, null, 1));
        items.add(item(22, "MAP", legacy("chest.main-ip", "count", String.valueOf(addressBans.size())),
                lore("chest.main-ip-lore", "count", String.valueOf(addressBans.size())), "section:ip:1", null, null, 1));
        items.add(item(24, "CLOCK", legacy("chest.main-temp", "count", String.valueOf(temporary)),
                lore("chest.main-temp-lore", "count", String.valueOf(temporary)), "section:temp:1", null, null, 1));
        items.add(item(31, "BOOK", legacy("chest.main-history", "count", String.valueOf(history)),
                lore("chest.main-history-lore", "count", String.valueOf(history)), "section:history:1", null, null, 1));
        items.add(item(49, "SUNFLOWER", legacy("chest.button-refresh"), lore("chest.button-refresh-lore"),
                "main", null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-main"), items);
    }

    public JsonObject buildSectionPanel(String rawSection, int requestedPage) {
        String section = rawSection == null ? "" : rawSection.trim().toLowerCase(Locale.ROOT);
        return switch (section) {
            case "players" -> playersPanel(requestedPage);
            case "ip" -> addressesPanel(requestedPage);
            case "temp" -> temporaryPanel(requestedPage);
            case "history" -> historyListPanel(requestedPage);
            default -> buildMainPanel();
        };
    }

    private JsonObject playersPanel(int requestedPage) {
        List<PlayerBan> bans = banService.playerBans();
        int pages = pages(bans.size(), CONTENT_SLOTS);
        int page = clampPage(requestedPage, pages);
        List<ChestItem> items = new ArrayList<>();
        if (bans.isEmpty()) {
            items.add(emptyItem());
        } else {
            int from = (page - 1) * CONTENT_SLOTS;
            int to = Math.min(bans.size(), from + CONTENT_SLOTS);
            int slot = 0;
            for (int i = from; i < to; i++) {
                items.add(playerBanItem(slot++, bans.get(i), "PLAYER_HEAD"));
            }
        }
        addNavigation(items, "section:players", page, pages, bans.size(), "main");
        return panel(legacy("chest.title-players", "page", String.valueOf(page), "pages", String.valueOf(pages)), items);
    }

    private JsonObject addressesPanel(int requestedPage) {
        List<AddressBan> bans = banService.addressBans();
        int pages = pages(bans.size(), CONTENT_SLOTS);
        int page = clampPage(requestedPage, pages);
        List<ChestItem> items = new ArrayList<>();
        if (bans.isEmpty()) {
            items.add(emptyItem());
        } else {
            int from = (page - 1) * CONTENT_SLOTS;
            int to = Math.min(bans.size(), from + CONTENT_SLOTS);
            int slot = 0;
            for (int i = from; i < to; i++) {
                items.add(addressBanItem(slot++, bans.get(i), "MAP"));
            }
        }
        addNavigation(items, "section:ip", page, pages, bans.size(), "main");
        return panel(legacy("chest.title-ip", "page", String.valueOf(page), "pages", String.valueOf(pages)), items);
    }

    private JsonObject temporaryPanel(int requestedPage) {
        List<TemporaryItem> entries = new ArrayList<>();
        for (PlayerBan ban : banService.playerBans()) {
            if (ban.temporary()) {
                entries.add(new TemporaryItem(ban, null));
            }
        }
        for (AddressBan ban : banService.addressBans()) {
            if (ban.temporary()) {
                entries.add(new TemporaryItem(null, ban));
            }
        }
        entries.sort(Comparator.comparingLong(TemporaryItem::expiresAt));
        int pages = pages(entries.size(), CONTENT_SLOTS);
        int page = clampPage(requestedPage, pages);
        List<ChestItem> items = new ArrayList<>();
        if (entries.isEmpty()) {
            items.add(emptyItem());
        } else {
            int from = (page - 1) * CONTENT_SLOTS;
            int to = Math.min(entries.size(), from + CONTENT_SLOTS);
            int slot = 0;
            for (int i = from; i < to; i++) {
                TemporaryItem entry = entries.get(i);
                if (entry.playerBan() != null) {
                    items.add(playerBanItem(slot++, entry.playerBan(), "PLAYER_HEAD"));
                } else {
                    items.add(addressBanItem(slot++, entry.addressBan(), "CLOCK"));
                }
            }
        }
        addNavigation(items, "section:temp", page, pages, entries.size(), "main");
        return panel(legacy("chest.title-temp", "page", String.valueOf(page), "pages", String.valueOf(pages)), items);
    }

    private JsonObject historyListPanel(int requestedPage) {
        List<BanHistoryEntry> entries = banService.history();
        int pages = pages(entries.size(), CONTENT_SLOTS);
        int page = clampPage(requestedPage, pages);
        List<ChestItem> items = new ArrayList<>();
        if (entries.isEmpty()) {
            items.add(emptyItem());
        } else {
            int from = (page - 1) * CONTENT_SLOTS;
            int to = Math.min(entries.size(), from + CONTENT_SLOTS);
            int slot = 0;
            for (int i = from; i < to; i++) {
                items.add(historyItem(slot++, entries.get(i), true));
            }
        }
        addNavigation(items, "section:history", page, pages, entries.size(), "main");
        return panel(legacy("chest.title-history", "page", String.valueOf(page), "pages", String.valueOf(pages)), items);
    }

    public JsonObject buildInfoPanel(String rawType, String rawTarget) {
        String kind = rawType == null ? "p" : rawType.trim().toLowerCase(Locale.ROOT);
        String target = rawTarget == null ? "" : rawTarget.trim();
        if (kind.startsWith("a")) {
            return addressInfoPanel(target);
        }
        return playerInfoPanel(target);
    }

    private JsonObject playerInfoPanel(String target) {
        if (!CommandUtil.isValidNickname(target)) {
            return notFoundPanel("Некорректный ник: " + target, "section:players:1");
        }
        Optional<PlayerBan> banOptional = banService.findPlayerBan(target);
        if (banOptional.isEmpty()) {
            return notFoundPanel(legacy("messages.info-not-found", "target", target), "section:players:1");
        }
        PlayerBan ban = banOptional.get();
        String noValue = state.messages().text("menu.no-value", "—");
        List<String> lore = new ArrayList<>(playerHoverLore(ban));
        Optional<PlayerProfile> profile = banService.profileForBan(ban);
        String headUuid = ban.uuid();
        if (profile.isPresent()) {
            PlayerProfile value = profile.get();
            if (headUuid == null || headUuid.isBlank()) {
                headUuid = value.uuid();
            }
            lore.add(legacy("chest.profile-names", "names", String.join(", ", value.knownNames())));
            lore.add(legacy("chest.profile-addresses", "addresses",
                    value.knownAddresses().isEmpty() ? noValue : String.join(", ", value.knownAddresses())));
            lore.add(legacy("chest.profile-first-seen", "date", DurationUtil.formatDateTime(value.firstSeen())));
            lore.add(legacy("chest.profile-last-seen", "date", DurationUtil.formatDateTime(value.lastSeen())));
        }
        String encoded = RemoteControlService.encodeTarget(ban.name());
        List<ChestItem> items = new ArrayList<>();
        items.add(item(13, "PLAYER_HEAD", legacy("chest.item-player-name", "player", ban.name()), lore, null,
                headUuid, ban.name(), 1));
        items.add(item(29, "RED_DYE", legacy("chest.button-unban"),
                lore("chest.button-unban-lore", "target", ban.name()), "unban:p:" + encoded, null, null, 1));
        items.add(item(31, "BOOK", legacy("chest.button-history"), lore("chest.button-history-lore"),
                "hist:p:" + encoded + ":1", null, null, 1));
        items.add(item(33, "ARROW", legacy("chest.button-back"), List.of(), "section:players:1", null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-info"), items);
    }

    private JsonObject addressInfoPanel(String target) {
        String address = AddressUtil.normalize(target);
        if (address == null) {
            return notFoundPanel("Некорректный IP-адрес: " + target, "section:ip:1");
        }
        Optional<AddressBan> banOptional = banService.findAddressBan(address);
        if (banOptional.isEmpty()) {
            return notFoundPanel(legacy("messages.info-not-found", "target", address), "section:ip:1");
        }
        AddressBan ban = banOptional.get();
        String encoded = RemoteControlService.encodeTarget(ban.address());
        List<ChestItem> items = new ArrayList<>();
        items.add(item(13, "MAP", legacy("chest.item-address-name", "ip", ban.address()),
                addressHoverLore(ban), null, null, null, 1));
        items.add(item(29, "RED_DYE", legacy("chest.button-unban"),
                lore("chest.button-unban-lore", "target", ban.address()), "unban:a:" + encoded, null, null, 1));
        items.add(item(31, "BOOK", legacy("chest.button-history"), lore("chest.button-history-lore"),
                "hist:a:" + encoded + ":1", null, null, 1));
        items.add(item(33, "ARROW", legacy("chest.button-back"), List.of(), "section:ip:1", null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-info"), items);
    }

    public JsonObject buildHistoryPanel(String rawType, String rawTarget, int requestedPage) {
        String kind = rawType == null ? "p" : rawType.trim().toLowerCase(Locale.ROOT);
        String target = rawTarget == null ? "" : rawTarget.trim();
        boolean address = kind.startsWith("a");
        List<BanHistoryEntry> entries;
        String displayTarget;
        String encoded;
        String section;
        if (address) {
            String normalized = AddressUtil.normalize(target);
            if (normalized == null) {
                return notFoundPanel("Некорректный IP-адрес: " + target, "section:ip:1");
            }
            entries = banService.addressHistory(normalized);
            displayTarget = normalized;
            encoded = RemoteControlService.encodeTarget(normalized);
            section = "a";
        } else {
            if (!CommandUtil.isValidNickname(target)) {
                return notFoundPanel("Некорректный ник: " + target, "section:players:1");
            }
            entries = banService.playerHistory(target);
            displayTarget = target;
            encoded = RemoteControlService.encodeTarget(target);
            section = "p";
        }
        int pages = pages(entries.size(), CONTENT_SLOTS);
        int page = clampPage(requestedPage, pages);
        List<ChestItem> items = new ArrayList<>();
        if (entries.isEmpty()) {
            items.add(emptyItem());
        } else {
            int from = (page - 1) * CONTENT_SLOTS;
            int to = Math.min(entries.size(), from + CONTENT_SLOTS);
            int slot = 0;
            for (int i = from; i < to; i++) {
                items.add(historyItem(slot++, entries.get(i), false));
            }
        }
        addNavigation(items, "hist:" + section + ":" + encoded, page, pages, entries.size(), "main");
        return panel(legacy("chest.title-target-history", "target", displayTarget,
                "page", String.valueOf(page), "pages", String.valueOf(pages)), items);
    }

    private JsonObject buildConfirmPanel(String rawType, String rawTarget) {
        boolean address = rawType != null && rawType.trim().toLowerCase(Locale.ROOT).startsWith("a");
        String target = address ? AddressUtil.normalize(rawTarget) : (rawTarget == null ? "" : rawTarget.trim());
        if (target == null || (!address && !CommandUtil.isValidNickname(target))) {
            return notFoundPanel("Некорректная цель: " + rawTarget, "main");
        }
        String encoded = RemoteControlService.encodeTarget(target);
        String section = address ? "a" : "p";
        List<ChestItem> items = new ArrayList<>();
        if (address) {
            items.add(item(13, "MAP", legacy("chest.item-address-name", "ip", target),
                    lore("chest.confirm-address-lore", "target", target), null, null, null, 1));
        } else {
            String headUuid = banService.findPlayerBan(target).map(PlayerBan::uuid).orElse(null);
            items.add(item(13, "PLAYER_HEAD", legacy("chest.item-player-name", "player", target),
                    lore("chest.confirm-player-lore", "target", target), null, headUuid, target, 1));
        }
        items.add(item(29, "LIME_CONCRETE", legacy("chest.button-confirm"), List.of(),
                "do-unban:" + section + ":" + encoded, null, null, 1));
        items.add(item(33, "RED_CONCRETE", legacy("chest.button-cancel"), List.of(),
                "info:" + section + ":" + encoded, null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-confirm"), items);
    }

    private JsonObject executeUnban(String rawType, String rawTarget, Player player) {
        boolean address = rawType != null && rawType.trim().toLowerCase(Locale.ROOT).startsWith("a");
        String target = rawTarget == null ? "" : rawTarget.trim();
        RemoteAction action = address ? RemoteAction.unbanAddress(target) : RemoteAction.unbanPlayer(target);
        RemoteResult result;
        try {
            result = control.executeActionDirect(action, player.getUsername());
        } catch (RuntimeException e) {
            logger.warn("Не удалось выполнить разбан из chest-меню: {}", e.getClass().getSimpleName());
            result = new RemoteResult(false, "Не удалось выполнить действие.");
        }
        return buildResultPanel(result);
    }

    private JsonObject buildResultPanel(RemoteResult result) {
        List<ChestItem> items = new ArrayList<>();
        String icon = result.success() ? "LIME_CONCRETE" : "RED_CONCRETE";
        String display = legacy(result.success() ? "chest.result-success" : "chest.result-error");
        String text = result.text() == null ? "" : result.text();
        items.add(item(22, icon, display, lore("chest.result-lore", "text", text), null, null, null, 1));
        items.add(item(45, "ARROW", legacy("chest.button-back"), List.of(), "main", null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-result"), items);
    }

    private JsonObject notFoundPanel(String text, String backAction) {
        List<ChestItem> items = new ArrayList<>();
        items.add(item(22, "PAPER", legacy("chest.target-not-found", "text", text), List.of(), null, null, null, 1));
        items.add(item(45, "ARROW", legacy("chest.button-back"), List.of(), backAction, null, null, 1));
        items.add(closeItem());
        return panel(legacy("chest.title-info"), items);
    }

    private ChestItem playerBanItem(int slot, PlayerBan ban, String icon) {
        String headUuid = ban.uuid();
        if (headUuid == null || headUuid.isBlank()) {
            headUuid = banService.profileForBan(ban).map(PlayerProfile::uuid).orElse(null);
        }
        return item(slot, icon, legacy("chest.item-player-name", "player", ban.name()), playerHoverLore(ban),
                "info:p:" + RemoteControlService.encodeTarget(ban.name()), headUuid, ban.name(), 1);
    }

    private ChestItem addressBanItem(int slot, AddressBan ban, String icon) {
        return item(slot, icon, legacy("chest.item-address-name", "ip", ban.address()), addressHoverLore(ban),
                "info:a:" + RemoteControlService.encodeTarget(ban.address()), null, null, 1);
    }

    private ChestItem historyItem(int slot, BanHistoryEntry entry, boolean withAction) {
        String actionLabel = historyAction(entry.action());
        String duration = entry.durationMillis() > 0L
                ? DurationUtil.formatDuration(entry.durationMillis())
                : state.messages().text("menu.no-value", "—");
        String date = DurationUtil.formatDateTime(entry.timestamp());
        String display = legacy("menu.history-line",
                "date", date,
                "action", actionLabel,
                "target", entry.target(),
                "reason", entry.reason(),
                "actor", entry.actor(),
                "duration", duration);
        List<String> lore = lore("menu.history-hover",
                "target", entry.target(),
                "action", actionLabel,
                "date", date,
                "reason", entry.reason(),
                "actor", entry.actor(),
                "duration", duration);
        boolean playerType = BanHistoryEntry.TYPE_PLAYER.equals(entry.type());
        String icon = playerType ? "PLAYER_HEAD" : "MAP";
        String headUuid = playerType ? entry.uuid() : null;
        String headName = playerType ? entry.target() : null;
        String action = null;
        if (withAction) {
            String encoded = RemoteControlService.encodeTarget(entry.target() == null ? "" : entry.target());
            action = (playerType ? "hist:p:" : "hist:a:") + encoded + ":1";
        }
        return item(slot, icon, display, lore, action, headUuid, headName, 1);
    }

    private List<String> playerHoverLore(PlayerBan ban) {
        String noValue = state.messages().text("menu.no-value", "—");
        Optional<? extends Player> online = banService.onlinePlayer(ban.name());
        Player onlinePlayer = online.orElse(null);
        boolean temporary = ban.temporary();
        String status = state.messages().value(temporary ? "info-status-temporary" : "info-status-permanent");
        String until = temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : state.messages().value("info-until-permanent");
        String remaining = temporary ? DurationUtil.formatRemaining(ban.expiresAt())
                : state.messages().value("info-remaining-permanent");
        String uuid = ban.uuid() == null ? noValue : ban.uuid();
        String onlineText = onlinePlayer != null
                ? state.messages().text("menu.online-yes", "да")
                : state.messages().text("menu.online-no", "нет");
        String server = noValue;
        if (onlinePlayer != null) {
            server = onlinePlayer.getCurrentServer()
                    .map(connection -> connection.getServerInfo().getName())
                    .orElse(noValue);
        }
        return lore("menu.player-hover",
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
                "history", String.valueOf(banService.playerHistoryCount(ban)));
    }

    private List<String> addressHoverLore(AddressBan ban) {
        boolean temporary = ban.temporary();
        String status = state.messages().value(temporary ? "info-status-temporary" : "info-status-permanent");
        String until = temporary ? DurationUtil.formatDateTime(ban.expiresAt()) : state.messages().value("info-until-permanent");
        String remaining = temporary ? DurationUtil.formatRemaining(ban.expiresAt())
                : state.messages().value("info-remaining-permanent");
        return lore("menu.address-hover",
                "ip", ban.address(),
                "status", status,
                "reason", ban.reason(),
                "banned_by", ban.bannedBy(),
                "banned_at", DurationUtil.formatDateTime(ban.bannedAt()),
                "until", until,
                "remaining", remaining,
                "history", String.valueOf(banService.addressHistoryCount(ban)));
    }

    private void addNavigation(List<ChestItem> items, String navPrefix, int page, int pages, int total, String backAction) {
        items.add(item(45, "ARROW", legacy("chest.button-back"), List.of(), backAction, null, null, 1));
        if (page > 1) {
            items.add(item(48, "ARROW", legacy("chest.button-prev"), List.of(),
                    navPrefix + ":" + (page - 1), null, null, 1));
        }
        items.add(item(50, "PAPER", legacy("chest.page-indicator", "page", String.valueOf(page), "pages", String.valueOf(pages)),
                lore("chest.page-indicator-lore", "total", String.valueOf(total)), null, null, null, 1));
        if (page < pages) {
            items.add(item(52, "ARROW", legacy("chest.button-next"), List.of(),
                    navPrefix + ":" + (page + 1), null, null, 1));
        }
    }

    private ChestItem emptyItem() {
        return item(22, "PAPER", legacy("chest.empty"), List.of(), null, null, null, 1);
    }

    private ChestItem closeItem() {
        return item(53, "BARRIER", legacy("chest.button-close"), List.of(), "close", null, null, 1);
    }

    private ChestItem item(int slot, String icon, String display, List<String> lore, String action,
                           String headUuid, String headName, int amount) {
        int slotValue = Math.max(0, Math.min(53, slot));
        int amountValue = Math.max(1, Math.min(64, amount));
        return new ChestItem(slotValue, icon, display == null ? "" : display,
                lore == null ? List.of() : List.copyOf(lore), action, headUuid, headName, amountValue);
    }

    private JsonObject panel(String title, List<ChestItem> items) {
        JsonObject object = new JsonObject();
        object.addProperty("type", "open");
        object.addProperty("title", title == null ? "" : title);
        JsonArray array = new JsonArray();
        for (ChestItem item : items) {
            JsonObject entry = new JsonObject();
            entry.addProperty("slot", item.slot());
            entry.addProperty("icon", item.icon());
            entry.addProperty("display", item.display());
            JsonArray lore = new JsonArray();
            for (String line : item.lore()) {
                lore.add(line == null ? "" : line);
            }
            entry.add("lore", lore);
            if (item.action() != null && !item.action().isEmpty()) {
                entry.addProperty("action", item.action());
            }
            if (item.headUuid() != null && !item.headUuid().isBlank()) {
                entry.addProperty("headUuid", item.headUuid());
            }
            if (item.headName() != null && !item.headName().isBlank()) {
                entry.addProperty("headName", item.headName());
            }
            if (item.amount() > 1) {
                entry.addProperty("amount", item.amount());
            }
            array.add(entry);
        }
        object.add("items", array);
        return object;
    }

    private String legacy(String path, String... placeholders) {
        return LEGACY.serialize(state.messages().template(path, placeholders));
    }

    private List<String> lore(String path, String... placeholders) {
        String text = legacy(path, placeholders);
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            lines.add(line);
        }
        return lines;
    }

    private String historyAction(String action) {
        if (action == null) {
            return "";
        }
        Messages messages = state.messages();
        return switch (action.toLowerCase(Locale.ROOT)) {
            case BanHistoryEntry.ACTION_BAN -> messages.value("history-action-ban");
            case BanHistoryEntry.ACTION_TEMPBAN -> messages.value("history-action-tempban");
            case BanHistoryEntry.ACTION_UNBAN -> messages.value("history-action-unban");
            case BanHistoryEntry.ACTION_EXPIRE -> messages.value("history-action-expire");
            default -> action;
        };
    }

    public boolean canUse(Player player) {
        return player != null && (player.hasPermission(PermissionNodes.ADMIN) || player.hasPermission(PermissionNodes.COMMAND_PROXYBANMENU));
    }

    private int pages(int total, int pageSize) {
        return total <= 0 ? 1 : (total + pageSize - 1) / pageSize;
    }

    private int clampPage(int requested, int pages) {
        return Math.max(1, Math.min(requested, pages));
    }

    private int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private record ChestItem(int slot, String icon, String display, List<String> lore, String action,
                             String headUuid, String headName, int amount) {
    }

    private record TemporaryItem(PlayerBan playerBan, AddressBan addressBan) {

        private long expiresAt() {
            return playerBan != null ? playerBan.expiresAt() : addressBan.expiresAt();
        }
    }
}
