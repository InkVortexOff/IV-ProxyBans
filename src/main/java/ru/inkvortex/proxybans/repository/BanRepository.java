package ru.inkvortex.proxybans.repository;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.BanHistoryEntry;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.model.PlayerProfile;
import ru.inkvortex.proxybans.util.AddressUtil;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public final class BanRepository {

    private static final Type STORAGE_TYPE = new TypeToken<StorageData>() {
    }.getType();
    private static final int MAX_HISTORY_ENTRIES = 2000;
    private static final long PROFILE_SAVE_INTERVAL_MILLIS = 60_000L;

    private final Path file;
    private final Logger logger;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Map<String, PlayerBan> playerBans = new LinkedHashMap<>();
    private final Map<String, AddressBan> addressBans = new LinkedHashMap<>();
    private final List<BanHistoryEntry> history = new ArrayList<>();
    private final Map<String, PlayerProfile> profiles = new LinkedHashMap<>();
    private final Map<String, String> profileNameIndex = new HashMap<>();

    public BanRepository(Path file, Logger logger) throws IOException {
        this.file = file;
        this.logger = logger;
        load();
    }

    private void load() throws IOException {
        if (!Files.exists(file)) {
            return;
        }
        StorageData data;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            data = gson.fromJson(reader, STORAGE_TYPE);
        } catch (JsonParseException e) {
            Path backup = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
            Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
            logger.error("Файл банов повреждён, создана резервная копия: {}", backup, e);
            return;
        }
        if (data == null) {
            return;
        }
        if (data.profiles != null) {
            for (PlayerProfile raw : data.profiles.values()) {
                PlayerProfile profile = sanitizeProfile(raw);
                if (profile != null) {
                    profiles.put(profile.uuid(), profile);
                }
            }
            for (PlayerProfile profile : profiles.values()) {
                indexProfile(profile);
            }
        }
        if (data.history != null) {
            for (BanHistoryEntry raw : data.history) {
                BanHistoryEntry entry = sanitizeHistoryEntry(raw);
                if (entry != null) {
                    addHistoryInternal(entry);
                }
            }
        }
        long now = System.currentTimeMillis();
        boolean dirty = false;
        if (data.players != null) {
            for (PlayerBan raw : data.players.values()) {
                PlayerBan ban = sanitizePlayerBan(raw);
                if (ban == null) {
                    continue;
                }
                if (ban.isExpired(now)) {
                    addHistoryInternal(expireEntry(ban));
                    dirty = true;
                } else {
                    playerBans.put(normalizeName(ban.name()), ban);
                }
            }
        }
        if (data.addresses != null) {
            for (AddressBan raw : data.addresses.values()) {
                AddressBan ban = sanitizeAddressBan(raw);
                if (ban == null) {
                    continue;
                }
                if (ban.isExpired(now)) {
                    addHistoryInternal(expireEntry(ban));
                    dirty = true;
                } else {
                    addressBans.put(ban.address(), ban);
                }
            }
        }
        if (dirty) {
            save();
        }
    }

    private PlayerBan sanitizePlayerBan(PlayerBan raw) {
        if (raw == null || raw.name() == null || raw.name().isBlank()) {
            return null;
        }
        String name = raw.name().trim();
        String uuid = raw.uuid() == null || raw.uuid().isBlank() ? null : raw.uuid().trim();
        String reason = raw.reason() == null || raw.reason().isBlank() ? "Причина не указана" : raw.reason();
        String bannedBy = raw.bannedBy() == null || raw.bannedBy().isBlank() ? "CONSOLE" : raw.bannedBy();
        long bannedAt = Math.max(0L, raw.bannedAt());
        long expiresAt = Math.max(0L, raw.expiresAt());
        return new PlayerBan(name, uuid, reason, bannedBy, bannedAt, expiresAt);
    }

    private AddressBan sanitizeAddressBan(AddressBan raw) {
        if (raw == null) {
            return null;
        }
        String address = AddressUtil.normalize(raw.address());
        if (address == null) {
            logger.warn("Пропущена запись бана с некорректным IP-адресом: {}", raw.address());
            return null;
        }
        String reason = raw.reason() == null || raw.reason().isBlank() ? "Причина не указана" : raw.reason();
        String bannedBy = raw.bannedBy() == null || raw.bannedBy().isBlank() ? "CONSOLE" : raw.bannedBy();
        long bannedAt = Math.max(0L, raw.bannedAt());
        long expiresAt = Math.max(0L, raw.expiresAt());
        return new AddressBan(address, reason, bannedBy, bannedAt, expiresAt);
    }

    private BanHistoryEntry sanitizeHistoryEntry(BanHistoryEntry raw) {
        if (raw == null || raw.type() == null || raw.action() == null || raw.target() == null || raw.target().isBlank()) {
            return null;
        }
        String type = raw.type().trim().toLowerCase(Locale.ROOT);
        String action = raw.action().trim().toLowerCase(Locale.ROOT);
        if (!BanHistoryEntry.TYPE_PLAYER.equals(type) && !BanHistoryEntry.TYPE_ADDRESS.equals(type)) {
            return null;
        }
        if (!BanHistoryEntry.ACTION_BAN.equals(action)
                && !BanHistoryEntry.ACTION_TEMPBAN.equals(action)
                && !BanHistoryEntry.ACTION_UNBAN.equals(action)
                && !BanHistoryEntry.ACTION_EXPIRE.equals(action)) {
            return null;
        }
        String target = raw.target().trim();
        if (BanHistoryEntry.TYPE_ADDRESS.equals(type)) {
            target = AddressUtil.normalize(target);
            if (target == null) {
                return null;
            }
        }
        String uuid = raw.uuid() == null || raw.uuid().isBlank() ? null : raw.uuid().trim();
        String reason = raw.reason() == null || raw.reason().isBlank() ? "Причина не указана" : raw.reason();
        String actor = raw.actor() == null || raw.actor().isBlank() ? BanHistoryEntry.ACTOR_SYSTEM : raw.actor();
        long timestamp = Math.max(0L, raw.timestamp());
        long durationMillis = Math.max(0L, raw.durationMillis());
        return new BanHistoryEntry(type, action, target, uuid, reason, actor, timestamp, durationMillis);
    }

    private BanHistoryEntry expireEntry(PlayerBan ban) {
        return new BanHistoryEntry(
                BanHistoryEntry.TYPE_PLAYER,
                BanHistoryEntry.ACTION_EXPIRE,
                ban.name(),
                ban.uuid(),
                ban.reason(),
                BanHistoryEntry.ACTOR_SYSTEM,
                ban.expiresAt(),
                0L
        );
    }

    private BanHistoryEntry expireEntry(AddressBan ban) {
        return new BanHistoryEntry(
                BanHistoryEntry.TYPE_ADDRESS,
                BanHistoryEntry.ACTION_EXPIRE,
                ban.address(),
                null,
                ban.reason(),
                BanHistoryEntry.ACTOR_SYSTEM,
                ban.expiresAt(),
                0L
        );
    }

    private void addHistoryInternal(BanHistoryEntry entry) {
        if (entry == null) {
            return;
        }
        history.add(entry);
        while (history.size() > MAX_HISTORY_ENTRIES) {
            history.remove(0);
        }
    }

    private void restoreHistory(List<BanHistoryEntry> snapshot) {
        history.clear();
        history.addAll(snapshot);
    }

    private PlayerProfile sanitizeProfile(PlayerProfile raw) {
        if (raw == null || raw.uuid() == null || raw.uuid().isBlank()) {
            return null;
        }
        UUID parsed = parseUuid(raw.uuid());
        if (parsed == null) {
            return null;
        }
        String uuid = parsed.toString();
        Map<String, PlayerProfile.NameRecord> nameMap = new LinkedHashMap<>();
        if (raw.names() != null) {
            for (PlayerProfile.NameRecord record : raw.names()) {
                if (record == null || record.name() == null || record.name().isBlank()) {
                    continue;
                }
                String name = record.name().trim();
                long first = Math.max(0L, record.firstSeen());
                long last = Math.max(first, record.lastSeen());
                String key = normalizeName(name);
                PlayerProfile.NameRecord existing = nameMap.get(key);
                if (existing == null) {
                    nameMap.put(key, new PlayerProfile.NameRecord(name, first, last));
                } else {
                    nameMap.put(key, new PlayerProfile.NameRecord(
                            existing.name(),
                            Math.min(existing.firstSeen(), first),
                            Math.max(existing.lastSeen(), last)
                    ));
                }
            }
        }
        String currentName = raw.currentName() == null ? "" : raw.currentName().trim();
        if (currentName.isEmpty() && !nameMap.isEmpty()) {
            currentName = nameMap.values().iterator().next().name();
        }
        if (currentName.isEmpty()) {
            return null;
        }
        long firstSeen = Math.max(0L, raw.firstSeen());
        long lastSeen = Math.max(firstSeen, raw.lastSeen());
        if (!nameMap.containsKey(normalizeName(currentName))) {
            nameMap.put(normalizeName(currentName), new PlayerProfile.NameRecord(currentName, firstSeen, lastSeen));
        }
        Map<String, PlayerProfile.AddressRecord> addressMap = new LinkedHashMap<>();
        if (raw.addresses() != null) {
            for (PlayerProfile.AddressRecord record : raw.addresses()) {
                if (record == null) {
                    continue;
                }
                String address = AddressUtil.normalize(record.address());
                if (address == null) {
                    continue;
                }
                long first = Math.max(0L, record.firstSeen());
                long last = Math.max(first, record.lastSeen());
                PlayerProfile.AddressRecord existing = addressMap.get(address);
                if (existing == null) {
                    addressMap.put(address, new PlayerProfile.AddressRecord(address, first, last));
                } else {
                    addressMap.put(address, new PlayerProfile.AddressRecord(
                            address,
                            Math.min(existing.firstSeen(), first),
                            Math.max(existing.lastSeen(), last)
                    ));
                }
            }
        }
        return new PlayerProfile(
                uuid,
                currentName,
                firstSeen,
                lastSeen,
                List.copyOf(nameMap.values()),
                List.copyOf(addressMap.values())
        );
    }

    private void indexProfile(PlayerProfile profile) {
        for (PlayerProfile.NameRecord record : profile.names()) {
            String key = normalizeName(record.name());
            String existingUuid = profileNameIndex.get(key);
            if (existingUuid == null) {
                profileNameIndex.put(key, profile.uuid());
                continue;
            }
            PlayerProfile existing = profiles.get(existingUuid);
            if (existing == null || existing.lastSeen() < profile.lastSeen()) {
                profileNameIndex.put(key, profile.uuid());
            }
        }
    }

    private void saveQuietly(String reason) {
        try {
            save();
        } catch (IOException e) {
            logger.warn("Не удалось сохранить файл банов ({})", reason, e);
        }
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

    public synchronized PlayerProfile recordProfile(String uuidString, String username, String normalizedAddress, long now) {
        UUID parsed = parseUuid(uuidString);
        if (parsed == null) {
            throw new IllegalArgumentException("Некорректный UUID профиля");
        }
        String uuid = parsed.toString();
        String name = username == null ? "" : username.trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Пустое имя профиля");
        }
        String address = normalizedAddress == null ? null : AddressUtil.normalize(normalizedAddress);
        PlayerProfile existing = profiles.get(uuid);
        if (existing == null) {
            List<PlayerProfile.AddressRecord> addresses = address == null
                    ? List.of()
                    : List.of(new PlayerProfile.AddressRecord(address, now, now));
            PlayerProfile profile = new PlayerProfile(
                    uuid,
                    name,
                    now,
                    now,
                    List.of(new PlayerProfile.NameRecord(name, now, now)),
                    addresses
            );
            profiles.put(uuid, profile);
            indexProfile(profile);
            saveQuietly("создание профиля игрока");
            return profile;
        }
        boolean changed = false;
        boolean nameChanged = !existing.currentName().equalsIgnoreCase(name);
        List<PlayerProfile.NameRecord> names = new ArrayList<>(existing.names());
        int nameIndex = -1;
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).name().equalsIgnoreCase(name)) {
                nameIndex = i;
                break;
            }
        }
        if (nameIndex >= 0) {
            PlayerProfile.NameRecord record = names.get(nameIndex);
            if (!record.name().equals(name)) {
                changed = true;
            }
            names.set(nameIndex, new PlayerProfile.NameRecord(name, record.firstSeen(), now));
        } else {
            names.add(new PlayerProfile.NameRecord(name, now, now));
            changed = true;
        }
        List<PlayerProfile.AddressRecord> addresses = new ArrayList<>(existing.addresses());
        if (address != null) {
            int addressIndex = -1;
            for (int i = 0; i < addresses.size(); i++) {
                if (addresses.get(i).address().equals(address)) {
                    addressIndex = i;
                    break;
                }
            }
            if (addressIndex >= 0) {
                PlayerProfile.AddressRecord record = addresses.get(addressIndex);
                addresses.set(addressIndex, new PlayerProfile.AddressRecord(address, record.firstSeen(), now));
            } else {
                addresses.add(new PlayerProfile.AddressRecord(address, now, now));
                changed = true;
            }
        }
        PlayerProfile updated = new PlayerProfile(
                uuid,
                name,
                existing.firstSeen(),
                now,
                List.copyOf(names),
                List.copyOf(addresses)
        );
        profiles.put(uuid, updated);
        if (changed || nameChanged) {
            indexProfile(updated);
        }
        if (changed || nameChanged || now - existing.lastSeen() >= PROFILE_SAVE_INTERVAL_MILLIS) {
            saveQuietly("обновление профиля игрока");
        }
        return updated;
    }

    private void save() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        StorageData data = new StorageData();
        data.players = new TreeMap<>(playerBans);
        data.addresses = new TreeMap<>(addressBans);
        data.history = new ArrayList<>(history);
        data.profiles = new TreeMap<>(profiles);
        Path temp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                gson.toJson(data, STORAGE_TYPE, writer);
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        Iterator<Map.Entry<String, PlayerBan>> playerIterator = playerBans.entrySet().iterator();
        while (playerIterator.hasNext()) {
            PlayerBan ban = playerIterator.next().getValue();
            if (ban.isExpired(now)) {
                playerIterator.remove();
                addHistoryInternal(expireEntry(ban));
                changed = true;
            }
        }
        Iterator<Map.Entry<String, AddressBan>> addressIterator = addressBans.entrySet().iterator();
        while (addressIterator.hasNext()) {
            AddressBan ban = addressIterator.next().getValue();
            if (ban.isExpired(now)) {
                addressIterator.remove();
                addHistoryInternal(expireEntry(ban));
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        try {
            save();
        } catch (IOException e) {
            logger.warn("Не удалось сохранить файл банов после удаления истёкших записей", e);
        }
    }

    private static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    public synchronized PlayerProfile ensureProfile(String uuidString, String username, long now) {
        UUID parsed = parseUuid(uuidString);
        if (parsed == null) {
            throw new IllegalArgumentException("Некорректный UUID профиля");
        }
        PlayerProfile existing = profiles.get(parsed.toString());
        if (existing != null) {
            return existing;
        }
        return recordProfile(parsed.toString(), username, null, now);
    }

    public synchronized Optional<PlayerProfile> findProfile(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(profiles.get(uuid.toString()));
    }

    public synchronized Optional<PlayerProfile> findProfile(String uuidString) {
        UUID parsed = parseUuid(uuidString);
        if (parsed == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(profiles.get(parsed.toString()));
    }

    public synchronized Optional<PlayerProfile> findProfileByNickname(String nickname) {
        if (nickname == null || nickname.isBlank()) {
            return Optional.empty();
        }
        String key = normalizeName(nickname);
        String uuid = profileNameIndex.get(key);
        if (uuid != null) {
            PlayerProfile profile = profiles.get(uuid);
            if (profile != null) {
                return Optional.of(profile);
            }
        }
        for (PlayerProfile profile : profiles.values()) {
            if (profile.currentName().equalsIgnoreCase(nickname.trim())) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<PlayerBan> findPlayerBanByProfile(PlayerProfile profile) {
        purgeExpired();
        if (profile == null) {
            return Optional.empty();
        }
        String uuid = profile.uuid();
        for (PlayerBan ban : playerBans.values()) {
            if (ban.uuid() != null && ban.uuid().equalsIgnoreCase(uuid)) {
                return Optional.of(ban);
            }
        }
        for (PlayerProfile.NameRecord record : profile.names()) {
            PlayerBan ban = playerBans.get(normalizeName(record.name()));
            if (ban != null) {
                return Optional.of(ban);
            }
        }
        return Optional.ofNullable(playerBans.get(normalizeName(profile.currentName())));
    }

    public synchronized List<BanHistoryEntry> historyForPlayer(PlayerProfile profile) {
        purgeExpired();
        if (profile == null) {
            return List.of();
        }
        String uuid = profile.uuid();
        Set<String> aliases = new HashSet<>();
        aliases.add(normalizeName(profile.currentName()));
        for (PlayerProfile.NameRecord record : profile.names()) {
            aliases.add(normalizeName(record.name()));
        }
        List<BanHistoryEntry> result = new ArrayList<>();
        for (BanHistoryEntry entry : history) {
            if (!BanHistoryEntry.TYPE_PLAYER.equalsIgnoreCase(entry.type())) {
                continue;
            }
            boolean matches = entry.uuid() != null && entry.uuid().equalsIgnoreCase(uuid);
            if (!matches) {
                matches = aliases.contains(normalizeName(entry.target()));
            }
            if (matches) {
                result.add(entry);
            }
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    public synchronized Optional<PlayerBan> findPlayerBan(String username, UUID uuid) {
        purgeExpired();
        if (username != null && !username.isBlank()) {
            PlayerBan byName = playerBans.get(normalizeName(username));
            if (byName != null) {
                return Optional.of(byName);
            }
        }
        if (uuid != null) {
            String id = uuid.toString();
            for (PlayerBan ban : playerBans.values()) {
                if (ban.uuid() != null && ban.uuid().equalsIgnoreCase(id)) {
                    return Optional.of(ban);
                }
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<AddressBan> findAddressBan(String rawAddress) {
        String address = AddressUtil.normalize(rawAddress);
        if (address == null) {
            return Optional.empty();
        }
        purgeExpired();
        return Optional.ofNullable(addressBans.get(address));
    }

    public synchronized void addPlayerBan(PlayerBan ban) throws IOException {
        addPlayerBan(ban, null);
    }

    public synchronized void addPlayerBan(PlayerBan ban, BanHistoryEntry entry) throws IOException {
        String key = normalizeName(ban.name());
        PlayerBan previous = playerBans.put(key, ban);
        List<BanHistoryEntry> historySnapshot = new ArrayList<>(history);
        addHistoryInternal(entry);
        try {
            save();
        } catch (IOException e) {
            if (previous == null) {
                playerBans.remove(key);
            } else {
                playerBans.put(key, previous);
            }
            restoreHistory(historySnapshot);
            throw e;
        }
    }

    public synchronized Optional<PlayerBan> removePlayerBan(String name) throws IOException {
        return removePlayerBan(name, null);
    }

    public synchronized Optional<PlayerBan> removePlayerBan(String name, String historyActor) throws IOException {
        return removePlayerBan(name, null, null, historyActor);
    }

    public synchronized Optional<PlayerBan> removePlayerBan(String name, UUID uuid, List<String> aliases, String historyActor) throws IOException {
        purgeExpired();
        String matchedKey = null;
        PlayerBan previous = null;
        String id = uuid == null ? null : uuid.toString();
        if (id != null) {
            for (Map.Entry<String, PlayerBan> entry : playerBans.entrySet()) {
                PlayerBan ban = entry.getValue();
                if (ban.uuid() != null && ban.uuid().equalsIgnoreCase(id)) {
                    matchedKey = entry.getKey();
                    previous = ban;
                    break;
                }
            }
        }
        if (previous == null && name != null) {
            String key = normalizeName(name);
            previous = playerBans.get(key);
            if (previous != null) {
                matchedKey = key;
            }
        }
        if (previous == null && aliases != null) {
            for (String alias : aliases) {
                String key = normalizeName(alias);
                previous = playerBans.get(key);
                if (previous != null) {
                    matchedKey = key;
                    break;
                }
            }
        }
        if (previous == null || matchedKey == null) {
            return Optional.empty();
        }
        playerBans.remove(matchedKey);
        List<BanHistoryEntry> historySnapshot = new ArrayList<>(history);
        if (historyActor != null) {
            addHistoryInternal(new BanHistoryEntry(
                    BanHistoryEntry.TYPE_PLAYER,
                    BanHistoryEntry.ACTION_UNBAN,
                    previous.name(),
                    previous.uuid(),
                    previous.reason(),
                    historyActor,
                    System.currentTimeMillis(),
                    0L
            ));
        }
        try {
            save();
        } catch (IOException e) {
            playerBans.put(matchedKey, previous);
            restoreHistory(historySnapshot);
            throw e;
        }
        return Optional.of(previous);
    }

    public synchronized void addAddressBan(AddressBan ban) throws IOException {
        addAddressBan(ban, null);
    }

    public synchronized void addAddressBan(AddressBan ban, BanHistoryEntry entry) throws IOException {
        String key = AddressUtil.normalize(ban.address());
        if (key == null) {
            throw new IllegalArgumentException("Некорректный IP-адрес");
        }
        AddressBan previous = addressBans.put(key, ban);
        List<BanHistoryEntry> historySnapshot = new ArrayList<>(history);
        addHistoryInternal(entry);
        try {
            save();
        } catch (IOException e) {
            if (previous == null) {
                addressBans.remove(key);
            } else {
                addressBans.put(key, previous);
            }
            restoreHistory(historySnapshot);
            throw e;
        }
    }

    public synchronized Optional<AddressBan> removeAddressBan(String rawAddress) throws IOException {
        return removeAddressBan(rawAddress, null);
    }

    public synchronized Optional<AddressBan> removeAddressBan(String rawAddress, String historyActor) throws IOException {
        String key = AddressUtil.normalize(rawAddress);
        if (key == null) {
            return Optional.empty();
        }
        purgeExpired();
        AddressBan previous = addressBans.remove(key);
        if (previous == null) {
            return Optional.empty();
        }
        List<BanHistoryEntry> historySnapshot = new ArrayList<>(history);
        if (historyActor != null) {
            addHistoryInternal(new BanHistoryEntry(
                    BanHistoryEntry.TYPE_ADDRESS,
                    BanHistoryEntry.ACTION_UNBAN,
                    previous.address(),
                    null,
                    previous.reason(),
                    historyActor,
                    System.currentTimeMillis(),
                    0L
            ));
        }
        try {
            save();
        } catch (IOException e) {
            addressBans.put(key, previous);
            restoreHistory(historySnapshot);
            throw e;
        }
        return Optional.of(previous);
    }

    public synchronized List<String> bannedPlayerNames() {
        purgeExpired();
        return playerBans.values().stream()
                .map(PlayerBan::name)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public synchronized List<String> bannedAddresses() {
        purgeExpired();
        return addressBans.keySet().stream()
                .sorted()
                .toList();
    }

    public synchronized List<PlayerBan> allPlayerBans() {
        purgeExpired();
        return playerBans.values().stream()
                .sorted(Comparator.comparingLong(PlayerBan::bannedAt).reversed())
                .toList();
    }

    public synchronized List<AddressBan> allAddressBans() {
        purgeExpired();
        return addressBans.values().stream()
                .sorted(Comparator.comparingLong(AddressBan::bannedAt).reversed())
                .toList();
    }

    public synchronized List<BanHistoryEntry> historyFor(String type, String target, UUID uuid) {
        purgeExpired();
        if (type == null || target == null || target.isBlank()) {
            return List.of();
        }
        String normalizedTarget = target.trim();
        if (BanHistoryEntry.TYPE_ADDRESS.equalsIgnoreCase(type)) {
            normalizedTarget = AddressUtil.normalize(normalizedTarget);
            if (normalizedTarget == null) {
                return List.of();
            }
        }
        String id = uuid == null ? null : uuid.toString();
        List<BanHistoryEntry> result = new ArrayList<>();
        for (BanHistoryEntry entry : history) {
            if (!entry.type().equalsIgnoreCase(type)) {
                continue;
            }
            boolean matches = entry.target().equalsIgnoreCase(normalizedTarget);
            if (!matches && id != null && entry.uuid() != null && entry.uuid().equalsIgnoreCase(id)) {
                matches = true;
            }
            if (matches) {
                result.add(entry);
            }
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    public int historyCount(String type, String target, UUID uuid) {
        return historyFor(type, target, uuid).size();
    }

    public synchronized List<BanHistoryEntry> allHistory() {
        purgeExpired();
        List<BanHistoryEntry> result = new ArrayList<>(history);
        Collections.reverse(result);
        return List.copyOf(result);
    }

    private static final class StorageData {
        private Map<String, PlayerBan> players = new LinkedHashMap<>();
        private Map<String, AddressBan> addresses = new LinkedHashMap<>();
        private List<BanHistoryEntry> history = new ArrayList<>();
        private Map<String, PlayerProfile> profiles = new LinkedHashMap<>();
    }
}
