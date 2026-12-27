package ru.inkvortex.proxybans.bot;

import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.model.PlayerProfile;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.service.OperationResult;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;

public final class RemoteControlService {

    private static final long PENDING_TTL_MILLIS = 600_000L;
    private static final int MAX_PENDING_ACTIONS = 500;

    private final BanService banService;
    private final PluginState state;
    private final Map<String, PendingAction> pendingActions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public RemoteControlService(BanService banService, PluginState state) {
        this.banService = banService;
        this.state = state;
    }

    public static String encodeTarget(String target) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(target.getBytes(StandardCharsets.UTF_8));
    }

    public static String decodeTarget(String encoded) {
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    public boolean totpRequired() {
        return TotpService.isConfigured(state.config().remoteTotpSecret());
    }

    public boolean verifyTotp(String code) {
        return TotpService.verify(state.config().remoteTotpSecret(), code, System.currentTimeMillis());
    }

    public RemotePanel mainPanel() {
        List<PlayerBan> players = banService.playerBans();
        List<AddressBan> addresses = banService.addressBans();
        List<BanHistoryEntry> history = banService.history();
        long temporary = players.stream().filter(PlayerBan::temporary).count()
                + addresses.stream().filter(AddressBan::temporary).count();
        String text = "IV-ProxyBans — удалённое управление\n"
                + "Активных банов игроков: " + players.size() + "\n"
                + "Активных банов IP: " + addresses.size() + "\n"
                + "Временных банов: " + temporary + "\n"
                + "Записей в истории: " + history.size() + "\n"
                + "Выберите раздел:";
        List<List<RemotePanel.Button>> rows = new ArrayList<>();
        rows.add(List.of(
                button("Игроки (" + players.size() + ")", "sec:players:1"),
                button("IP-адреса (" + addresses.size() + ")", "sec:ip:1")
        ));
        rows.add(List.of(
                button("Временные (" + temporary + ")", "sec:temp:1"),
                button("История (" + history.size() + ")", "sec:history:1")
        ));
        rows.add(List.of(
                button("Выдать бан", "ban:new"),
                button("Обновить", "menu")
        ));
        return new RemotePanel(text, rows);
    }

    public RemotePanel sectionPanel(String rawSection, int requestedPage) {
        String section = rawSection == null ? "" : rawSection.trim().toLowerCase(Locale.ROOT);
        return switch (section) {
            case "players" -> playersPanel(requestedPage);
            case "ip" -> addressesPanel(requestedPage);
            case "temp" -> temporaryPanel(requestedPage);
            case "history" -> historyListPanel(requestedPage);
            default -> mainPanel();
        };
    }

    private RemotePanel playersPanel(int requestedPage) {
        int pageSize = state.config().remotePageSize();
        List<PlayerBan> bans = banService.playerBans();
        int pages = pages(bans.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        StringBuilder text = new StringBuilder("Забаненные игроки (всего: ")
                .append(bans.size()).append("), стр. ").append(page).append('/').append(pages).append('\n');
        List<List<RemotePanel.Button>> rows = new ArrayList<>();
        if (bans.isEmpty()) {
            text.append("В этом разделе пока пусто.");
        } else {
            int from = (page - 1) * pageSize;
            int to = Math.min(bans.size(), from + pageSize);
            for (int i = from; i < to; i++) {
                PlayerBan ban = bans.get(i);
                text.append(i + 1).append(". ").append(ban.name()).append(" — ").append(ban.reason())
                        .append(" (до: ")
                        .append(ban.temporary() ? DurationUtil.formatDateTime(ban.expiresAt()) : "навсегда")
                        .append(")\n");
                String target = encodeTarget(ban.name());
                rows.add(List.of(
                        button("Инфо", "info:p:" + target),
                        button("Разбанить", "unban:p:" + target)
                ));
            }
        }
        addNavigation(rows, "players", page, pages);
        return new RemotePanel(text.toString().trim(), rows);
    }

    private RemotePanel addressesPanel(int requestedPage) {
        int pageSize = state.config().remotePageSize();
        List<AddressBan> bans = banService.addressBans();
        int pages = pages(bans.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        StringBuilder text = new StringBuilder("Забаненные IP-адреса (всего: ")
                .append(bans.size()).append("), стр. ").append(page).append('/').append(pages).append('\n');
        List<List<RemotePanel.Button>> rows = new ArrayList<>();
        if (bans.isEmpty()) {
            text.append("В этом разделе пока пусто.");
        } else {
            int from = (page - 1) * pageSize;
            int to = Math.min(bans.size(), from + pageSize);
            for (int i = from; i < to; i++) {
                AddressBan ban = bans.get(i);
                text.append(i + 1).append(". ").append(ban.address()).append(" — ").append(ban.reason())
                        .append(" (до: ")
                        .append(ban.temporary() ? DurationUtil.formatDateTime(ban.expiresAt()) : "навсегда")
                        .append(")\n");
                String target = encodeTarget(ban.address());
                rows.add(List.of(
                        button("Инфо", "info:a:" + target),
                        button("Разбанить", "unban:a:" + target)
                ));
            }
        }
        addNavigation(rows, "ip", page, pages);
        return new RemotePanel(text.toString().trim(), rows);
    }

    private RemotePanel temporaryPanel(int requestedPage) {
        List<TemporaryItem> items = new ArrayList<>();
        for (PlayerBan ban : banService.playerBans()) {
            if (ban.temporary()) {
                items.add(new TemporaryItem(ban, null));
            }
        }
        for (AddressBan ban : banService.addressBans()) {
            if (ban.temporary()) {
                items.add(new TemporaryItem(null, ban));
            }
        }
        items.sort(Comparator.comparingLong(TemporaryItem::expiresAt));
        int pageSize = state.config().remotePageSize();
        int pages = pages(items.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        StringBuilder text = new StringBuilder("Временные баны (всего: ")
                .append(items.size()).append("), стр. ").append(page).append('/').append(pages).append('\n');
        List<List<RemotePanel.Button>> rows = new ArrayList<>();
        if (items.isEmpty()) {
            text.append("В этом разделе пока пусто.");
        } else {
            int from = (page - 1) * pageSize;
            int to = Math.min(items.size(), from + pageSize);
            for (int i = from; i < to; i++) {
                TemporaryItem item = items.get(i);
                if (item.playerBan() != null) {
                    PlayerBan ban = item.playerBan();
                    text.append(i + 1).append(". ").append(ban.name()).append(" — ").append(ban.reason())
                            .append(" (осталось: ").append(DurationUtil.formatRemaining(ban.expiresAt())).append(")\n");
                    String target = encodeTarget(ban.name());
                    rows.add(List.of(
                            button("Инфо", "info:p:" + target),
                            button("Разбанить", "unban:p:" + target)
                    ));
                } else {
                    AddressBan ban = item.addressBan();
                    text.append(i + 1).append(". ").append(ban.address()).append(" — ").append(ban.reason())
                            .append(" (осталось: ").append(DurationUtil.formatRemaining(ban.expiresAt())).append(")\n");
                    String target = encodeTarget(ban.address());
                    rows.add(List.of(
                            button("Инфо", "info:a:" + target),
                            button("Разбанить", "unban:a:" + target)
                    ));
                }
            }
        }
        addNavigation(rows, "temp", page, pages);
        return new RemotePanel(text.toString().trim(), rows);
    }

    private RemotePanel historyListPanel(int requestedPage) {
        int pageSize = state.config().remotePageSize();
        List<BanHistoryEntry> entries = banService.history();
        int pages = pages(entries.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        StringBuilder text = new StringBuilder("История наказаний (всего: ")
                .append(entries.size()).append("), стр. ").append(page).append('/').append(pages).append('\n');
        if (entries.isEmpty()) {
            text.append("В этом разделе пока пусто.");
        } else {
            int from = (page - 1) * pageSize;
            int to = Math.min(entries.size(), from + pageSize);
            for (int i = from; i < to; i++) {
                text.append(historyLine(entries.get(i))).append('\n');
            }
        }
        List<List<RemotePanel.Button>> rows = new ArrayList<>();
        addNavigation(rows, "history", page, pages);
        return new RemotePanel(text.toString().trim(), rows);
    }

    public RemotePanel infoPanel(String type, String rawTarget) {
        String kind = type == null ? "p" : type.trim().toLowerCase(Locale.ROOT);
        String target = rawTarget == null ? "" : rawTarget.trim();
        if (kind.startsWith("a")) {
            return addressInfoPanel(target);
        }
        return playerInfoPanel(target);
    }

    private RemotePanel playerInfoPanel(String target) {
        if (!CommandUtil.isValidNickname(target)) {
            return notFoundPanel("Некорректный ник: " + target, "players");
        }
        Optional<PlayerBan> banOptional = banService.findPlayerBan(target);
        if (banOptional.isEmpty()) {
            return notFoundPanel("Активный бан для " + target + " не найден.", "players");
        }
        PlayerBan ban = banOptional.get();
        StringBuilder text = new StringBuilder("Карточка бана\n");
        text.append("Цель: ").append(ban.name()).append(" (игрок)\n");
        text.append("UUID: ").append(ban.uuid() == null ? "—" : ban.uuid()).append('\n');
        text.append("Причина: ").append(ban.reason()).append('\n');
        text.append("Забанил: ").append(ban.bannedBy()).append('\n');
        text.append("Выдан: ").append(DurationUtil.formatDateTime(ban.bannedAt())).append('\n');
        text.append("Статус: ").append(ban.temporary() ? "временный" : "навсегда").append('\n');
        text.append("Действует до: ")
                .append(ban.temporary() ? DurationUtil.formatDateTime(ban.expiresAt()) : "навсегда").append('\n');
        text.append("Осталось: ")
                .append(ban.temporary() ? DurationUtil.formatRemaining(ban.expiresAt()) : "—").append('\n');
        text.append("Записей в истории: ").append(banService.playerHistoryCount(ban)).append('\n');
        Optional<PlayerProfile> profile = banService.profileForBan(ban);
        if (profile.isPresent()) {
            PlayerProfile value = profile.get();
            text.append("Никнеймы: ").append(String.join(", ", value.knownNames())).append('\n');
            text.append("IP-адреса: ")
                    .append(value.knownAddresses().isEmpty() ? "—" : String.join(", ", value.knownAddresses())).append('\n');
            text.append("Первый вход: ").append(DurationUtil.formatDateTime(value.firstSeen())).append('\n');
            text.append("Последний вход: ").append(DurationUtil.formatDateTime(value.lastSeen())).append('\n');
        }
        String encoded = encodeTarget(ban.name());
        List<List<RemotePanel.Button>> rows = List.of(
                List.of(
                        button("Разбанить", "unban:p:" + encoded),
                        button("История", "hist:p:" + encoded + ":1")
                ),
                List.of(
                        button("Назад", "sec:players:1"),
                        button("В меню", "menu")
                )
        );
        return new RemotePanel(text.toString().trim(), rows);
    }

    private RemotePanel addressInfoPanel(String target) {
        String address = AddressUtil.normalize(target);
        if (address == null) {
            return notFoundPanel("Некорректный IP-адрес: " + target, "ip");
        }
        Optional<AddressBan> banOptional = banService.findAddressBan(address);
        if (banOptional.isEmpty()) {
            return notFoundPanel("Активный бан для " + address + " не найден.", "ip");
        }
        AddressBan ban = banOptional.get();
        StringBuilder text = new StringBuilder("Карточка бана\n");
        text.append("Цель: ").append(ban.address()).append(" (IP-адрес)\n");
        text.append("Причина: ").append(ban.reason()).append('\n');
        text.append("Забанил: ").append(ban.bannedBy()).append('\n');
        text.append("Выдан: ").append(DurationUtil.formatDateTime(ban.bannedAt())).append('\n');
        text.append("Статус: ").append(ban.temporary() ? "временный" : "навсегда").append('\n');
        text.append("Действует до: ")
                .append(ban.temporary() ? DurationUtil.formatDateTime(ban.expiresAt()) : "навсегда").append('\n');
        text.append("Осталось: ")
                .append(ban.temporary() ? DurationUtil.formatRemaining(ban.expiresAt()) : "—").append('\n');
        text.append("Записей в истории: ").append(banService.addressHistoryCount(ban));
        String encoded = encodeTarget(ban.address());
        List<List<RemotePanel.Button>> rows = List.of(
                List.of(
                        button("Разбанить", "unban:a:" + encoded),
                        button("История", "hist:a:" + encoded + ":1")
                ),
                List.of(
                        button("Назад", "sec:ip:1"),
                        button("В меню", "menu")
                )
        );
        return new RemotePanel(text.toString().trim(), rows);
    }

    private RemotePanel notFoundPanel(String message, String backSection) {
        List<List<RemotePanel.Button>> rows = List.of(
                List.of(
                        button("Назад", "sec:" + backSection + ":1"),
                        button("В меню", "menu")
                )
        );
        return new RemotePanel(message, rows);
    }

    public RemotePanel historyPanel(String type, String rawTarget, int requestedPage) {
        String kind = type == null ? "p" : type.trim().toLowerCase(Locale.ROOT);
        String target = rawTarget == null ? "" : rawTarget.trim();
        List<BanHistoryEntry> entries;
        String displayTarget;
        String encoded;
        String section;
        if (kind.startsWith("a")) {
            String address = AddressUtil.normalize(target);
            if (address == null) {
                return notFoundPanel("Некорректный IP-адрес: " + target, "ip");
            }
            entries = banService.addressHistory(address);
            displayTarget = address;
            encoded = encodeTarget(address);
            section = "a";
        } else {
            if (!CommandUtil.isValidNickname(target)) {
                return notFoundPanel("Некорректный ник: " + target, "players");
            }
            entries = banService.playerHistory(target);
            displayTarget = target;
            encoded = encodeTarget(target);
            section = "p";
        }
        int pageSize = state.config().remotePageSize();
        int pages = pages(entries.size(), pageSize);
        int page = clampPage(requestedPage, pages);
        StringBuilder text = new StringBuilder("История: ").append(displayTarget)
                .append(" (всего: ").append(entries.size()).append("), стр. ")
                .append(page).append('/').append(pages).append('\n');
        if (entries.isEmpty()) {
            text.append("Записей нет.");
        } else {
            int from = (page - 1) * pageSize;
            int to = Math.min(entries.size(), from + pageSize);
            for (int i = from; i < to; i++) {
                text.append(historyLine(entries.get(i))).append('\n');
            }
        }
        List<RemotePanel.Button> nav = new ArrayList<>();
        String prefix = "hist:" + section + ":" + encoded + ":";
        if (page > 1) {
            nav.add(button("Назад", prefix + (page - 1)));
        }
        if (page < pages) {
            nav.add(button("Вперёд", prefix + (page + 1)));
        }
        nav.add(button("К карточке", "info:" + section + ":" + encoded));
        nav.add(button("В меню", "menu"));
        return new RemotePanel(text.toString().trim(), List.of(nav));
    }

    public ActionRequest requestAction(RemoteAction action, String actorName, String platform,
                                       long chatId, long userId, String backSection, int backPage) {
        cleanupPending();
        String id = newPendingId();
        PendingAction pending = new PendingAction(
                id,
                action,
                actorName,
                platform,
                chatId,
                userId,
                backSection == null ? "players" : backSection,
                backPage,
                System.currentTimeMillis()
        );
        pendingActions.put(id, pending);
        boolean requiresTotp = totpRequired();
        return new ActionRequest(pending, requiresTotp, requiresTotp ? null : confirmationPanel(pending));
    }

    public RemotePanel confirmationPanel(PendingAction pending) {
        String text = "Подтвердите действие:\n" + describeAction(pending.action());
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("Подтвердить", "confirm:" + pending.id()),
                button("Отмена", "cancel:" + pending.id())
        ));
        return new RemotePanel(text, rows);
    }

    public RemotePanel totpPromptPanel(PendingAction pending) {
        String text = "Введите 6-значный код 2FA для подтверждения:\n"
                + describeAction(pending.action())
                + "\nЕсли код утерян, отправьте /cancel.";
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("Отмена", "cancel:" + pending.id())
        ));
        return new RemotePanel(text, rows);
    }

    public RemoteResult confirmAction(String pendingId, String actorName, long userId) {
        cleanupPending();
        PendingAction pending = pendingActions.get(pendingId);
        if (pending == null) {
            return new RemoteResult(false, "Действие не найдено или срок подтверждения истёк.");
        }
        if (pending.userId() != userId) {
            return new RemoteResult(false, "Подтвердить действие может только администратор, который его запросил.");
        }
        pendingActions.remove(pendingId);
        String actor = actorName == null || actorName.isBlank() ? pending.actorName() : actorName;
        return execute(pending.action(), actor);
    }

    public boolean cancelAction(String pendingId, long userId) {
        cleanupPending();
        PendingAction pending = pendingActions.get(pendingId);
        if (pending == null || pending.userId() != userId) {
            return false;
        }
        pendingActions.remove(pendingId);
        return true;
    }

    public RemoteResult executeActionDirect(RemoteAction action, String actorName) {
        cleanupPending();
        return execute(action, actorName);
    }

    public RemoteAction createBanAction(String rawTarget, String rawDuration, String rawReason, boolean durationRequired) {
        String target = rawTarget == null ? "" : rawTarget.trim();
        String durationText = rawDuration == null ? "" : rawDuration.trim();
        String address = AddressUtil.normalize(target);
        if (address == null && !CommandUtil.isValidNickname(target)) {
            throw new IllegalArgumentException("Укажите корректный ник или IP-адрес.");
        }
        long duration = 0L;
        if (durationText.isEmpty()) {
            if (durationRequired) {
                throw new IllegalArgumentException("Укажите срок, например 2h или 7d.");
            }
        } else {
            OptionalLong parsed = DurationUtil.parse(durationText);
            if (parsed.isEmpty()) {
                throw new IllegalArgumentException("Некорректный срок. Пример: 2h, 7d.");
            }
            duration = parsed.getAsLong();
        }
        String reason = CommandUtil.joinReason(
                new String[]{target, rawReason == null ? "" : rawReason},
                1,
                state.defaultReason(),
                state.maxReasonLength()
        );
        return address != null
                ? RemoteAction.banAddress(address, duration, reason)
                : RemoteAction.banPlayer(target, duration, reason);
    }

    private RemoteResult execute(RemoteAction action, String actorName) {
        return switch (action.type()) {
            case UNBAN_PLAYER -> unbanPlayer(action.target(), actorName);
            case UNBAN_ADDRESS -> unbanAddress(action.target(), actorName);
            case BAN_PLAYER, TEMP_BAN_PLAYER -> banPlayer(action, actorName);
            case BAN_ADDRESS, TEMP_BAN_ADDRESS -> banAddress(action, actorName);
        };
    }

    private RemoteResult unbanPlayer(String target, String actorName) {
        OperationResult<PlayerBan> result = banService.unbanPlayer(target, actorName);
        return switch (result.status()) {
            case SUCCESS -> new RemoteResult(true, "Игрок " + result.entry().name() + " разбанен.");
            case NOT_FOUND -> new RemoteResult(false, "Игрок " + target + " не найден в активных банах.");
            case INVALID -> new RemoteResult(false, "Некорректный ник.");
            case STORAGE_ERROR -> new RemoteResult(false, "Не удалось сохранить изменения.");
            default -> new RemoteResult(false, "Не удалось выполнить действие.");
        };
    }

    private RemoteResult unbanAddress(String target, String actorName) {
        OperationResult<AddressBan> result = banService.unbanAddress(target, actorName);
        return switch (result.status()) {
            case SUCCESS -> new RemoteResult(true, "IP-адрес " + result.entry().address() + " разбанен.");
            case NOT_FOUND -> new RemoteResult(false, "IP-адрес " + target + " не найден в активных банах.");
            case INVALID -> new RemoteResult(false, "Некорректный IP-адрес.");
            case STORAGE_ERROR -> new RemoteResult(false, "Не удалось сохранить изменения.");
            default -> new RemoteResult(false, "Не удалось выполнить действие.");
        };
    }

    private RemoteResult banPlayer(RemoteAction action, String actorName) {
        boolean temporary = action.type() == RemoteAction.Type.TEMP_BAN_PLAYER;
        OperationResult<PlayerBan> result = temporary
                ? banService.tempBanPlayer(action.target(), action.durationMillis(), action.reason(), actorName)
                : banService.banPlayer(action.target(), action.reason(), actorName);
        return switch (result.status()) {
            case SUCCESS -> new RemoteResult(true, temporary
                    ? "Игрок " + result.entry().name() + " временно забанен до "
                    + DurationUtil.formatDateTime(result.entry().expiresAt()) + "."
                    : "Игрок " + result.entry().name() + " забанен.");
            case ALREADY_EXISTS -> new RemoteResult(false, "Игрок " + result.entry().name() + " уже забанен.");
            case INVALID -> new RemoteResult(false, "Некорректный ник или срок.");
            case IMMUNE -> new RemoteResult(false, "Игрок " + action.target() + " имеет иммунитет.");
            case STORAGE_ERROR -> new RemoteResult(false, "Не удалось сохранить изменения.");
            default -> new RemoteResult(false, "Не удалось выполнить действие.");
        };
    }

    private RemoteResult banAddress(RemoteAction action, String actorName) {
        boolean temporary = action.type() == RemoteAction.Type.TEMP_BAN_ADDRESS;
        OperationResult<AddressBan> result = temporary
                ? banService.tempBanAddress(action.target(), action.durationMillis(), action.reason(), actorName)
                : banService.banAddress(action.target(), action.reason(), actorName);
        return switch (result.status()) {
            case SUCCESS -> new RemoteResult(true, temporary
                    ? "IP-адрес " + result.entry().address() + " временно забанен до "
                    + DurationUtil.formatDateTime(result.entry().expiresAt()) + "."
                    : "IP-адрес " + result.entry().address() + " забанен.");
            case ALREADY_EXISTS -> new RemoteResult(false, "IP-адрес " + result.entry().address() + " уже забанен.");
            case INVALID -> new RemoteResult(false, "Некорректный IP-адрес или срок.");
            case STORAGE_ERROR -> new RemoteResult(false, "Не удалось сохранить изменения.");
            default -> new RemoteResult(false, "Не удалось выполнить действие.");
        };
    }

    public RemotePanel playerBanPanel(PlayerBan ban) {
        StringBuilder text = new StringBuilder();
        text.append("Игрок ").append(ban.name())
                .append(ban.temporary() ? " временно забанен на прокси." : " забанен на прокси.").append('\n');
        text.append("Причина: ").append(ban.reason()).append('\n');
        text.append("Забанил: ").append(ban.bannedBy()).append('\n');
        if (ban.temporary()) {
            text.append("Срок: ").append(DurationUtil.formatDuration(ban.expiresAt() - ban.bannedAt()))
                    .append(", до ").append(DurationUtil.formatDateTime(ban.expiresAt()));
        } else {
            text.append("Срок: навсегда");
        }
        String target = encodeTarget(ban.name());
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("Карточка", "info:p:" + target),
                button("Разбанить", "unban:p:" + target)
        ));
        return new RemotePanel(text.toString(), rows);
    }

    public RemotePanel playerUnbanPanel(PlayerBan ban, String actor) {
        String text = "Игрок " + ban.name() + " разбанен.\nРазбанил: " + actor;
        String target = encodeTarget(ban.name());
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("История", "hist:p:" + target + ":1"),
                button("В меню", "menu")
        ));
        return new RemotePanel(text, rows);
    }

    public RemotePanel addressBanPanel(AddressBan ban) {
        StringBuilder text = new StringBuilder();
        text.append("IP-адрес ").append(ban.address())
                .append(ban.temporary() ? " временно забанен на прокси." : " забанен на прокси.").append('\n');
        text.append("Причина: ").append(ban.reason()).append('\n');
        text.append("Забанил: ").append(ban.bannedBy()).append('\n');
        if (ban.temporary()) {
            text.append("Срок: ").append(DurationUtil.formatDuration(ban.expiresAt() - ban.bannedAt()))
                    .append(", до ").append(DurationUtil.formatDateTime(ban.expiresAt()));
        } else {
            text.append("Срок: навсегда");
        }
        String target = encodeTarget(ban.address());
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("Карточка", "info:a:" + target),
                button("Разбанить", "unban:a:" + target)
        ));
        return new RemotePanel(text.toString(), rows);
    }

    public RemotePanel addressUnbanPanel(AddressBan ban, String actor) {
        String text = "IP-адрес " + ban.address() + " разбанен.\nРазбанил: " + actor;
        String target = encodeTarget(ban.address());
        List<List<RemotePanel.Button>> rows = List.of(List.of(
                button("История", "hist:a:" + target + ":1"),
                button("В меню", "menu")
        ));
        return new RemotePanel(text, rows);
    }

    public RemotePanel resultPanel(RemoteResult result) {
        return new RemotePanel(result.text(), List.of(List.of(button("В меню", "menu"))));
    }

    public String describeAction(RemoteAction action) {
        return switch (action.type()) {
            case UNBAN_PLAYER -> "Разбанить игрока " + action.target();
            case UNBAN_ADDRESS -> "Разбанить IP-адрес " + action.target();
            case BAN_PLAYER -> "Забанить игрока " + action.target() + "\nПричина: " + action.reason();
            case TEMP_BAN_PLAYER -> "Временно забанить игрока " + action.target()
                    + " на " + DurationUtil.formatDuration(action.durationMillis())
                    + "\nПричина: " + action.reason();
            case BAN_ADDRESS -> "Забанить IP-адрес " + action.target() + "\nПричина: " + action.reason();
            case TEMP_BAN_ADDRESS -> "Временно забанить IP-адрес " + action.target()
                    + " на " + DurationUtil.formatDuration(action.durationMillis())
                    + "\nПричина: " + action.reason();
        };
    }

    private String historyLine(BanHistoryEntry entry) {
        StringBuilder line = new StringBuilder();
        line.append(DurationUtil.formatDateTime(entry.timestamp()))
                .append(" | ").append(historyAction(entry.action()))
                .append(" | ").append(entry.target())
                .append(" | ").append(entry.reason())
                .append(" | (").append(entry.actor()).append(')');
        if (entry.durationMillis() > 0L) {
            line.append(" [").append(DurationUtil.formatDuration(entry.durationMillis())).append(']');
        }
        return line.toString();
    }

    private String historyAction(String action) {
        if (action == null) {
            return "";
        }
        return switch (action.toLowerCase(Locale.ROOT)) {
            case BanHistoryEntry.ACTION_BAN -> "Бан";
            case BanHistoryEntry.ACTION_TEMPBAN -> "Временный бан";
            case BanHistoryEntry.ACTION_UNBAN -> "Разбан";
            case BanHistoryEntry.ACTION_EXPIRE -> "Истёк";
            default -> action;
        };
    }

    private void addNavigation(List<List<RemotePanel.Button>> rows, String section, int page, int pages) {
        List<RemotePanel.Button> navigation = new ArrayList<>();
        if (page > 1) {
            navigation.add(button("Назад", "sec:" + section + ":" + (page - 1)));
        }
        if (page < pages) {
            navigation.add(button("Вперёд", "sec:" + section + ":" + (page + 1)));
        }
        navigation.add(button("В меню", "menu"));
        rows.add(navigation);
    }

    private int pages(int total, int pageSize) {
        return total <= 0 ? 1 : (total + pageSize - 1) / pageSize;
    }

    private int clampPage(int requested, int pages) {
        return Math.max(1, Math.min(requested, pages));
    }

    private RemotePanel.Button button(String label, String callbackData) {
        return new RemotePanel.Button(label, callbackData);
    }

    private String newPendingId() {
        byte[] bytes = new byte[5];
        String id;
        do {
            random.nextBytes(bytes);
            id = HexFormat.of().formatHex(bytes);
        } while (pendingActions.containsKey(id));
        return id;
    }

    private void cleanupPending() {
        long now = System.currentTimeMillis();
        pendingActions.entrySet().removeIf(entry -> now - entry.getValue().createdAt() > PENDING_TTL_MILLIS);
        if (pendingActions.size() > MAX_PENDING_ACTIONS) {
            List<String> ids = new ArrayList<>(pendingActions.keySet());
            for (int i = 0; i < ids.size() - MAX_PENDING_ACTIONS; i++) {
                pendingActions.remove(ids.get(i));
            }
        }
    }

    private record TemporaryItem(PlayerBan playerBan, AddressBan addressBan) {

        private long expiresAt() {
            return playerBan != null ? playerBan.expiresAt() : addressBan.expiresAt();
        }
    }
}
