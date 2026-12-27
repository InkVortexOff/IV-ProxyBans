package ru.inkvortex.proxybans.config;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PluginConfig {

    private static final String RESOURCE_NAME = "config.yml";
    private static final String DEFAULT_REASON = "Причина не указана";
    private static final String DEFAULT_CONSOLE_NAME = "CONSOLE";

    private final Path dataDirectory;
    private final Map<String, Object> root;

    private PluginConfig(Path dataDirectory, Map<String, Object> root) {
        this.dataDirectory = dataDirectory;
        this.root = root;
    }

    public static PluginConfig load(Path dataDirectory) throws IOException {
        Path baseDirectory = dataDirectory.toAbsolutePath().normalize();
        Files.createDirectories(baseDirectory);
        Path configFile = baseDirectory.resolve(RESOURCE_NAME);
        if (!Files.exists(configFile)) {
            try (InputStream in = openResource()) {
                Files.copy(in, configFile);
            }
        }
        Map<String, Object> defaults = readResource();
        Map<String, Object> custom;
        try (Reader reader = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
            custom = read(reader);
        } catch (YAMLException e) {
            throw new IOException("Некорректный YAML в config.yml", e);
        }
        return new PluginConfig(baseDirectory, merge(defaults, custom));
    }

    private static InputStream openResource() throws IOException {
        InputStream in = PluginConfig.class.getClassLoader().getResourceAsStream(RESOURCE_NAME);
        if (in == null) {
            throw new IOException("Ресурс config.yml не найден в jar");
        }
        return in;
    }

    private static Map<String, Object> readResource() throws IOException {
        try (Reader reader = new InputStreamReader(openResource(), StandardCharsets.UTF_8)) {
            return read(reader);
        } catch (YAMLException e) {
            throw new IOException("Некорректный YAML в ресурсе config.yml", e);
        }
    }

    private static Map<String, Object> read(Reader reader) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(options));
        Object loaded = yaml.load(reader);
        if (loaded == null) {
            return new LinkedHashMap<>();
        }
        if (!(loaded instanceof Map<?, ?> map)) {
            throw new YAMLException("Корневой элемент config.yml должен быть набором ключей");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return result;
    }

    private static Map<String, Object> merge(Map<String, Object> base, Map<String, Object> override) {
        Map<String, Object> result = new LinkedHashMap<>(base);
        for (Map.Entry<String, Object> entry : override.entrySet()) {
            Object overrideValue = entry.getValue();
            if (overrideValue == null) {
                continue;
            }
            Object baseValue = result.get(entry.getKey());
            if (baseValue instanceof Map<?, ?> baseMap && overrideValue instanceof Map<?, ?> overrideMap) {
                result.put(entry.getKey(), merge(copyMap(baseMap), copyMap(overrideMap)));
            } else {
                result.put(entry.getKey(), overrideValue);
            }
        }
        return result;
    }

    private static Map<String, Object> copyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return result;
    }

    public String string(String path, String fallback) {
        Object value = lookup(path);
        return value == null ? fallback : String.valueOf(value);
    }

    public int integer(String path, int fallback, int min, int max) {
        Object value = lookup(path);
        int parsed = fallback;
        if (value instanceof Number number) {
            parsed = number.intValue();
        } else if (value instanceof String text) {
            try {
                parsed = Integer.parseInt(text.trim());
            } catch (NumberFormatException e) {
                parsed = fallback;
            }
        }
        if (parsed < min) {
            return min;
        }
        if (parsed > max) {
            return max;
        }
        return parsed;
    }

    public boolean bool(String path, boolean fallback) {
        Object value = lookup(path);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            if ("true".equalsIgnoreCase(text.trim())) {
                return true;
            }
            if ("false".equalsIgnoreCase(text.trim())) {
                return false;
            }
        }
        return fallback;
    }

    public List<String> stringList(String path) {
        Object value = lookup(path);
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            List<String> result = new ArrayList<>();
            for (Object entry : list) {
                if (entry == null) {
                    continue;
                }
                String text = String.valueOf(entry).trim();
                if (!text.isEmpty()) {
                    result.add(text);
                }
            }
            return List.copyOf(result);
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? List.of() : List.of(text);
    }

    private Object lookup(String path) {
        Object current = root;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    public String defaultReason() {
        String value = string("settings.default-reason", DEFAULT_REASON).trim();
        return value.isEmpty() ? DEFAULT_REASON : value;
    }

    public int maxReasonLength() {
        return integer("settings.max-reason-length", 200, 1, 1000);
    }

    public int historyLimit() {
        return integer("settings.history-limit", 10, 1, 50);
    }

    public int menuPageSize() {
        return integer("settings.menu-page-size", 8, 1, 20);
    }

    public String consoleName() {
        String value = string("settings.console-name", DEFAULT_CONSOLE_NAME).trim();
        return value.isEmpty() ? DEFAULT_CONSOLE_NAME : value;
    }

    public boolean chestMenuEnabled() {
        return bool("settings.chest-menu", true);
    }

    public boolean telegramEnabled() {
        return bool("integrations.telegram.enabled", false);
    }

    public String telegramBotToken() {
        return string("integrations.telegram.bot-token", "").trim();
    }

    public List<String> telegramChatIds() {
        return stringList("integrations.telegram.chat-ids");
    }

    public List<String> telegramAllowedUserIds() {
        return stringList("integrations.telegram.allowed-user-ids");
    }

    public boolean discordEnabled() {
        return bool("integrations.discord.enabled", false);
    }

    public String discordBotToken() {
        return string("integrations.discord.bot-token", "").trim();
    }

    public List<String> discordChannelIds() {
        return stringList("integrations.discord.channel-ids");
    }

    public List<String> discordAllowedUserIds() {
        return stringList("integrations.discord.allowed-user-ids");
    }

    public List<String> discordAllowedRoleIds() {
        return stringList("integrations.discord.allowed-role-ids");
    }

    public String discordWebhookUrl() {
        return string("integrations.discord.webhook-url", "").trim();
    }

    public String remoteTotpSecret() {
        return string("integrations.remote.totp-secret", "").trim();
    }

    public int remotePageSize() {
        return integer("integrations.remote.page-size", 4, 1, 4);
    }

    public Path storagePath() {
        String configured = string("settings.storage-file", "bans.json").trim();
        if (configured.isEmpty()) {
            configured = "bans.json";
        }
        Path base = dataDirectory.toAbsolutePath().normalize();
        Path path = base.resolve(configured).normalize();
        if (path.equals(base) || !path.startsWith(base)) {
            throw new IllegalArgumentException("settings.storage-file должен указывать на файл внутри папки плагина");
        }
        return path;
    }
}
