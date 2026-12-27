package ru.inkvortex.proxybans.service;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.Messages;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.model.PlayerProfile;
import ru.inkvortex.proxybans.repository.BanRepository;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.DurationUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class BanService {

    private final ProxyServer proxy;
    private final BanRepository repository;
    private final PluginState state;
    private final Logger logger;
    private final List<BanEventListener> listeners = new CopyOnWriteArrayList<>();

    public BanService(ProxyServer proxy, BanRepository repository, PluginState state, Logger logger) {
        this.proxy = proxy;
        this.repository = repository;
        this.state = state;
        this.logger = logger;
    }

    public void addListener(BanEventListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    private void notifyListeners(Consumer<BanEventListener> action) {
        for (BanEventListener listener : listeners) {
            try {
                action.accept(listener);
            } catch (RuntimeException e) {
                logger.warn("Ошибка обработчика события бана", e);
            }
        }
    }

    public Optional<Component> denialFor(Player player) {
        if (player.hasPermission(PermissionNodes.IMMUNITY)) {
            return Optional.empty();
        }
        Optional<PlayerProfile> profile = repository.findProfile(player.getUniqueId());
        Optional<PlayerBan> playerBan = profile.isPresent()
                ? repository.findPlayerBanByProfile(profile.get())
                : repository.findPlayerBan(player.getUsername(), player.getUniqueId());
        if (playerBan.isPresent()) {
            return Optional.of(kickForPlayer(playerBan.get(), player.getUsername()));
        }
        Optional<AddressBan> addressBan = repository.findAddressBan(AddressUtil.normalize(player.getRemoteAddress()));
        if (addressBan.isPresent()) {
            return Optional.of(kickForAddress(addressBan.get(), player.getUsername()));
        }
        return Optional.empty();
    }

    public PlayerProfile recordLogin(Player player) {
        String address = AddressUtil.normalize(player.getRemoteAddress());
        try {
            return repository.recordProfile(player.getUniqueId().toString(), player.getUsername(), address, System.currentTimeMillis());
        } catch (RuntimeException e) {
            logger.warn("Не удалось обновить профиль игрока {}", player.getUsername(), e);
            return null;
        }
    }

    private Component kickForPlayer(PlayerBan ban, String connectingName) {
        Messages messages = state.messages();
        String playerName = connectingName == null || connectingName.isBlank() ? ban.name() : connectingName;
        if (ban.temporary()) {
            return messages.kick(
                    "player-temporary",
                    "player", playerName,
                    "reason", ban.reason(),
                    "banned_by", ban.bannedBy(),
                    "duration", DurationUtil.formatRemaining(ban.expiresAt()),
                    "until", DurationUtil.formatDateTime(ban.expiresAt())
            );
        }
        return messages.kick(
                "player",
                "player", playerName,
                "reason", ban.reason(),
                "banned_by", ban.bannedBy()
        );
    }

    private Component kickForAddress(AddressBan ban, String connectingName) {
        Messages messages = state.messages();
        String playerName = connectingName == null ? "" : connectingName;
        if (ban.temporary()) {
            return messages.kick(
                    "address-temporary",
                    "player", playerName,
                    "ip", ban.address(),
                    "reason", ban.reason(),
                    "banned_by", ban.bannedBy(),
                    "duration", DurationUtil.formatRemaining(ban.expiresAt()),
                    "until", DurationUtil.formatDateTime(ban.expiresAt())
            );
        }
        return messages.kick(
                "address",
                "player", playerName,
                "ip", ban.address(),
                "reason", ban.reason(),
                "banned_by", ban.bannedBy()
        );
    }

    private boolean matchesPlayer(PlayerBan ban, Player player) {
        if (ban.uuid() != null && ban.uuid().equalsIgnoreCase(player.getUniqueId().toString())) {
            return true;
        }
        return ban.name().equalsIgnoreCase(player.getUsername());
    }

    private void broadcast(Component message) {
        for (Player player : List.copyOf(proxy.getOnlinePlayers())) {
            player.sendMessage(message);
        }
        proxy.getConsoleCommandSource().sendMessage(message);
    }

    private void broadcastPlayerBan(PlayerBan ban) {
        Messages messages = state.messages();
        if (ban.temporary()) {
            broadcast(messages.broadcast(
                    "player-temp-banned",
                    "player", ban.name(),
                    "reason", ban.reason(),
                    "by", ban.bannedBy(),
                    "duration", DurationUtil.formatDuration(ban.expiresAt() - ban.bannedAt()),
                    "until", DurationUtil.formatDateTime(ban.expiresAt())
            ));
            return;
        }
        broadcast(messages.broadcast(
                "player-banned",
                "player", ban.name(),
                "reason", ban.reason(),
                "by", ban.bannedBy()
        ));
    }

    private void broadcastPlayerUnban(PlayerBan ban, String actor) {
        broadcast(state.messages().broadcast(
                "player-unbanned",
                "player", ban.name(),
                "by", actor
        ));
    }

    private void broadcastAddressBan(AddressBan ban) {
        Messages messages = state.messages();
        if (ban.temporary()) {
            broadcast(messages.broadcast(
                    "address-temp-banned",
                    "ip", ban.address(),
                    "reason", ban.reason(),
                    "by", ban.bannedBy(),
                    "duration", DurationUtil.formatDuration(ban.expiresAt() - ban.bannedAt()),
                    "until", DurationUtil.formatDateTime(ban.expiresAt())
            ));
            return;
        }
        broadcast(messages.broadcast(
                "address-banned",
                "ip", ban.address(),
                "reason", ban.reason(),
                "by", ban.bannedBy()
        ));
    }

    private void broadcastAddressUnban(AddressBan ban, String actor) {
        broadcast(state.messages().broadcast(
                "address-unbanned",
                "ip", ban.address(),
                "by", actor
        ));
    }

    public OperationResult<PlayerBan> banPlayer(String rawName, String reason, String actor) {
        return executePlayerBan(rawName, 0L, reason, actor);
    }

    public OperationResult<PlayerBan> tempBanPlayer(String rawName, long durationMillis, String reason, String actor) {
        if (durationMillis <= 0L) {
            return OperationResult.invalid();
        }
        return executePlayerBan(rawName, durationMillis, reason, actor);
    }

    private OperationResult<PlayerBan> executePlayerBan(String rawName, long durationMillis, String reason, String actor) {
        String name = rawName == null ? "" : rawName.trim();
        if (!CommandUtil.isValidNickname(name)) {
            return OperationResult.invalid();
        }
        long now = System.currentTimeMillis();
        PlayerProfile profile = null;
        UUID uuid = null;
        Optional<? extends Player> online = proxy.getPlayer(name);
        if (online.isPresent()) {
            Player player = online.get();
            name = player.getUsername();
            uuid = player.getUniqueId();
            try {
                profile = repository.recordProfile(uuid.toString(), name, AddressUtil.normalize(player.getRemoteAddress()), now);
            } catch (RuntimeException e) {
                logger.warn("Не удалось обновить профиль игрока {}", name, e);
            }
        } else {
            profile = resolveProfile(name).orElse(null);
            if (profile != null) {
                UUID profileUuid = parseUuid(profile.uuid());
                if (profileUuid != null) {
                    uuid = profileUuid;
                }
                name = profile.currentName();
            }
        }
        Optional<PlayerBan> existing = profile != null
                ? repository.findPlayerBanByProfile(profile)
                : repository.findPlayerBan(name, uuid);
        if (existing.isPresent()) {
            return OperationResult.alreadyExists(existing.get());
        }
        if (online.isPresent() && online.get().hasPermission(PermissionNodes.IMMUNITY)) {
            return OperationResult.immune();
        }
        long expiresAt = 0L;
        if (durationMillis > 0L) {
            if (Long.MAX_VALUE - now < durationMillis) {
                return OperationResult.invalid();
            }
            expiresAt = now + durationMillis;
        }
        PlayerBan ban = new PlayerBan(
                name,
                uuid == null ? null : uuid.toString(),
                reason,
                actor,
                now,
                expiresAt
        );
        BanHistoryEntry historyEntry = new BanHistoryEntry(
                BanHistoryEntry.TYPE_PLAYER,
                ban.temporary() ? BanHistoryEntry.ACTION_TEMPBAN : BanHistoryEntry.ACTION_BAN,
                ban.name(),
                ban.uuid(),
                ban.reason(),
                actor,
                ban.bannedAt(),
                ban.temporary() ? ban.expiresAt() - ban.bannedAt() : 0L
        );
        try {
            repository.addPlayerBan(ban, historyEntry);
        } catch (IOException e) {
            logger.error("Не удалось сохранить бан игрока {}", name, e);
            return OperationResult.storageError();
        }
        Component kick = kickForPlayer(ban, ban.name());
        int kicked = 0;
        for (Player player : List.copyOf(proxy.getOnlinePlayers())) {
            if (matchesPlayer(ban, player)) {
                player.disconnect(kick);
                kicked++;
            }
        }
        if (ban.temporary()) {
            logger.info("Игрок {} временно забанен на прокси до {}. Забанил: {}, причина: {}, отключено онлайн: {}",
                    ban.name(), DurationUtil.formatDateTime(ban.expiresAt()), actor, ban.reason(), kicked);
        } else {
            logger.info("Игрок {} забанен на прокси. Забанил: {}, причина: {}, отключено онлайн: {}",
                    ban.name(), actor, ban.reason(), kicked);
        }
        broadcastPlayerBan(ban);
        notifyListeners(listener -> listener.onPlayerBan(ban));
        return OperationResult.success(ban);
    }

    public OperationResult<PlayerBan> unbanPlayer(String rawName, String actor) {
        String name = rawName == null ? "" : rawName.trim();
        if (!CommandUtil.isValidNickname(name)) {
            return OperationResult.invalid();
        }
        try {
            PlayerProfile profile = resolveProfile(name).orElse(null);
            UUID uuid = profile == null ? null : parseUuid(profile.uuid());
            List<String> aliases = profile == null
                    ? null
                    : profile.names().stream().map(PlayerProfile.NameRecord::name).toList();
            Optional<PlayerBan> removed = repository.removePlayerBan(name, uuid, aliases, actor);
            if (removed.isEmpty()) {
                return OperationResult.notFound();
            }
            logger.info("Игрок {} разбанен на прокси. Разбанил: {}", removed.get().name(), actor);
            broadcastPlayerUnban(removed.get(), actor);
            notifyListeners(listener -> listener.onPlayerUnban(removed.get(), actor));
            return OperationResult.success(removed.get());
        } catch (IOException e) {
            logger.error("Не удалось сохранить разбан игрока {}", name, e);
            return OperationResult.storageError();
        }
    }

    public OperationResult<AddressBan> banAddress(String rawAddress, String reason, String actor) {
        return executeAddressBan(rawAddress, 0L, reason, actor);
    }

    public OperationResult<AddressBan> tempBanAddress(String rawAddress, long durationMillis, String reason, String actor) {
        if (durationMillis <= 0L) {
            return OperationResult.invalid();
        }
        return executeAddressBan(rawAddress, durationMillis, reason, actor);
    }

    private OperationResult<AddressBan> executeAddressBan(String rawAddress, long durationMillis, String reason, String actor) {
        String address = AddressUtil.normalize(rawAddress);
        if (address == null) {
            return OperationResult.invalid();
        }
        Optional<AddressBan> existing = repository.findAddressBan(address);
        if (existing.isPresent()) {
            return OperationResult.alreadyExists(existing.get());
        }
        long now = System.currentTimeMillis();
        long expiresAt = 0L;
        if (durationMillis > 0L) {
            if (Long.MAX_VALUE - now < durationMillis) {
                return OperationResult.invalid();
            }
            expiresAt = now + durationMillis;
        }
        AddressBan ban = new AddressBan(address, reason, actor, now, expiresAt);
        BanHistoryEntry historyEntry = new BanHistoryEntry(
                BanHistoryEntry.TYPE_ADDRESS,
                ban.temporary() ? BanHistoryEntry.ACTION_TEMPBAN : BanHistoryEntry.ACTION_BAN,
                ban.address(),
                null,
                ban.reason(),
                actor,
                ban.bannedAt(),
                ban.temporary() ? ban.expiresAt() - ban.bannedAt() : 0L
        );
        try {
            repository.addAddressBan(ban, historyEntry);
        } catch (IOException e) {
            logger.error("Не удалось сохранить бан IP {}", address, e);
            return OperationResult.storageError();
        }
        int kicked = 0;
        for (Player player : List.copyOf(proxy.getOnlinePlayers())) {
            if (!address.equals(AddressUtil.normalize(player.getRemoteAddress()))) {
                continue;
            }
            if (player.hasPermission(PermissionNodes.IMMUNITY)) {
                continue;
            }
            player.disconnect(kickForAddress(ban, player.getUsername()));
            kicked++;
        }
        if (ban.temporary()) {
            logger.info("IP {} временно забанен на прокси до {}. Забанил: {}, причина: {}, отключено онлайн: {}",
                    ban.address(), DurationUtil.formatDateTime(ban.expiresAt()), actor, ban.reason(), kicked);
        } else {
            logger.info("IP {} забанен на прокси. Забанил: {}, причина: {}, отключено онлайн: {}",
                    ban.address(), actor, ban.reason(), kicked);
        }
        broadcastAddressBan(ban);
        notifyListeners(listener -> listener.onAddressBan(ban));
        return OperationResult.success(ban);
    }

    public OperationResult<AddressBan> unbanAddress(String rawAddress, String actor) {
        String address = AddressUtil.normalize(rawAddress);
        if (address == null) {
            return OperationResult.invalid();
        }
        try {
            Optional<AddressBan> removed = repository.removeAddressBan(address, actor);
            if (removed.isEmpty()) {
                return OperationResult.notFound();
            }
            logger.info("IP {} разбанен на прокси. Разбанил: {}", removed.get().address(), actor);
            broadcastAddressUnban(removed.get(), actor);
            notifyListeners(listener -> listener.onAddressUnban(removed.get(), actor));
            return OperationResult.success(removed.get());
        } catch (IOException e) {
            logger.error("Не удалось сохранить разбан IP {}", address, e);
            return OperationResult.storageError();
        }
    }

    public Optional<PlayerProfile> resolveProfile(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (!CommandUtil.isValidNickname(name)) {
            return Optional.empty();
        }
        Optional<? extends Player> online = proxy.getPlayer(name);
        if (online.isPresent()) {
            return Optional.ofNullable(recordLogin(online.get()));
        }
        Optional<PlayerProfile> cached = repository.findProfileByNickname(name);
        if (cached.isPresent()) {
            return cached;
        }
        if (isOfflineMode()) {
            UUID offline = offlineUuid(name);
            try {
                return Optional.of(repository.ensureProfile(offline.toString(), name, System.currentTimeMillis()));
            } catch (RuntimeException e) {
                logger.warn("Не удалось создать офлайн-профиль для {}", name, e);
            }
        }
        return Optional.empty();
    }

    private boolean isOfflineMode() {
        try {
            return proxy.getConfiguration() != null && !proxy.getConfiguration().isOnlineMode();
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public Optional<PlayerProfile> profileForBan(PlayerBan ban) {
        if (ban == null) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(ban.uuid());
        if (uuid != null) {
            Optional<PlayerProfile> profile = repository.findProfile(uuid);
            if (profile.isPresent()) {
                return profile;
            }
        }
        return repository.findProfileByNickname(ban.name());
    }

    public Optional<PlayerBan> findPlayerBan(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (!CommandUtil.isValidNickname(name)) {
            return Optional.empty();
        }
        Optional<PlayerProfile> profile = resolveProfile(name);
        if (profile.isPresent()) {
            return repository.findPlayerBanByProfile(profile.get());
        }
        return repository.findPlayerBan(name, null);
    }

    public Optional<AddressBan> findAddressBan(String rawAddress) {
        return repository.findAddressBan(rawAddress);
    }

    public Optional<AddressBan> findAddressBanForPlayer(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return Optional.empty();
        }
        Optional<? extends Player> online = proxy.getPlayer(rawName.trim());
        if (online.isEmpty()) {
            return Optional.empty();
        }
        return repository.findAddressBan(AddressUtil.normalize(online.get().getRemoteAddress()));
    }

    public List<BanHistoryEntry> playerHistory(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (!CommandUtil.isValidNickname(name)) {
            return List.of();
        }
        Optional<PlayerProfile> profile = resolveProfile(name);
        if (profile.isPresent()) {
            return repository.historyForPlayer(profile.get());
        }
        return repository.historyFor(BanHistoryEntry.TYPE_PLAYER, name, null);
    }

    public List<BanHistoryEntry> addressHistory(String rawAddress) {
        String address = AddressUtil.normalize(rawAddress);
        if (address == null) {
            return List.of();
        }
        return repository.historyFor(BanHistoryEntry.TYPE_ADDRESS, address, null);
    }

    public List<BanHistoryEntry> history() {
        return repository.allHistory();
    }

    public List<PlayerBan> playerBans() {
        return repository.allPlayerBans();
    }

    public List<AddressBan> addressBans() {
        return repository.allAddressBans();
    }

    public int playerHistoryCount(PlayerBan ban) {
        Optional<PlayerProfile> profile = profileForBan(ban);
        if (profile.isPresent()) {
            return repository.historyForPlayer(profile.get()).size();
        }
        return repository.historyCount(BanHistoryEntry.TYPE_PLAYER, ban.name(), parseUuid(ban.uuid()));
    }

    public int addressHistoryCount(AddressBan ban) {
        return repository.historyCount(BanHistoryEntry.TYPE_ADDRESS, ban.address(), null);
    }

    public Optional<? extends Player> onlinePlayer(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return Optional.empty();
        }
        return proxy.getPlayer(rawName.trim());
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public List<String> suggestionTargets() {
        LinkedHashSet<String> targets = new LinkedHashSet<>();
        targets.addAll(bannedPlayerNames());
        targets.addAll(bannedAddresses());
        targets.addAll(onlinePlayerNames());
        return targets.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    public List<String> onlinePlayerNames() {
        return proxy.getOnlinePlayers().stream()
                .map(Player::getUsername)
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public List<String> onlineAddresses() {
        return proxy.getOnlinePlayers().stream()
                .map(player -> AddressUtil.normalize(player.getRemoteAddress()))
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    public List<String> bannedPlayerNames() {
        return repository.bannedPlayerNames();
    }

    public List<String> bannedAddresses() {
        return repository.bannedAddresses();
    }
}
