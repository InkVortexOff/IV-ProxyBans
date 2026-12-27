package ru.inkvortex.proxybans.bot;

import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.PluginConfig;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.model.AddressBan;
import ru.inkvortex.proxybans.model.PlayerBan;
import ru.inkvortex.proxybans.service.BanEventListener;
import ru.inkvortex.proxybans.service.BanService;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class BotManager implements AutoCloseable {

    private static final Pattern WEBHOOK_PATTERN = Pattern.compile(
            "^https://(discord|discordapp|ptb\\.discord|canary\\.discord)\\.com/api/webhooks/\\d+/[A-Za-z0-9_-]+$"
    );

    private final RemoteControlService control;
    private final PluginState state;
    private final Logger logger;
    private volatile TelegramBot telegram;
    private volatile DiscordBot discord;
    private boolean started;

    public BotManager(BanService banService, RemoteControlService control, PluginState state, Logger logger) {
        this.control = control;
        this.state = state;
        this.logger = logger;
        banService.addListener(new BanEventListener() {
            @Override
            public void onPlayerBan(PlayerBan ban) {
                notifyPanel(control.playerBanPanel(ban));
            }

            @Override
            public void onPlayerUnban(PlayerBan ban, String actor) {
                notifyPanel(control.playerUnbanPanel(ban, actor));
            }

            @Override
            public void onAddressBan(AddressBan ban) {
                notifyPanel(control.addressBanPanel(ban));
            }

            @Override
            public void onAddressUnban(AddressBan ban, String actor) {
                notifyPanel(control.addressUnbanPanel(ban, actor));
            }
        });
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        startBots();
    }

    public synchronized void restart() {
        if (!started) {
            return;
        }
        closeBots();
        startBots();
    }

    @Override
    public synchronized void close() {
        started = false;
        closeBots();
    }

    private void closeBots() {
        TelegramBot currentTelegram = telegram;
        telegram = null;
        if (currentTelegram != null) {
            currentTelegram.close();
        }
        DiscordBot currentDiscord = discord;
        discord = null;
        if (currentDiscord != null) {
            currentDiscord.close();
        }
    }

    private void startBots() {
        PluginConfig config = state.config();
        startTelegram(config);
        startDiscord(config);
    }

    private void startTelegram(PluginConfig config) {
        if (!config.telegramEnabled()) {
            return;
        }
        String token = config.telegramBotToken();
        if (token.isEmpty()) {
            logger.warn("Telegram-бот включён, но не заполнен integrations.telegram.bot-token");
            return;
        }
        Set<Long> chatIds = parseLongIds(config.telegramChatIds(), "integrations.telegram.chat-ids");
        Set<Long> allowedUsers = parseLongIds(config.telegramAllowedUserIds(), "integrations.telegram.allowed-user-ids");
        if (chatIds.isEmpty()) {
            logger.warn("Telegram-бот: не указаны integrations.telegram.chat-ids — уведомления и стартовая панель отправляться не будут");
        }
        if (chatIds.isEmpty() && allowedUsers.isEmpty()) {
            logger.warn("Telegram-бот: не настроен доступ — укажите allowed-user-ids или chat-ids");
        }
        TelegramBot bot = new TelegramBot(token, chatIds, allowedUsers, control, state, logger);
        telegram = bot;
        bot.start();
    }

    private void startDiscord(PluginConfig config) {
        if (!config.discordEnabled()) {
            return;
        }
        String token = config.discordBotToken();
        String webhook = config.discordWebhookUrl();
        if (token.isEmpty() && webhook.isEmpty()) {
            logger.warn("Discord-бот включён, но не заполнены integrations.discord.bot-token и webhook-url");
            return;
        }
        if (!webhook.isEmpty() && !WEBHOOK_PATTERN.matcher(webhook).matches()) {
            logger.warn("Discord: integrations.discord.webhook-url имеет неверный формат (ожидается https://discord.com/api/webhooks/ID/TOKEN)");
        }
        if (token.isEmpty()) {
            logger.warn("Discord: указан только webhook-url — уведомления работают, кнопки управления недоступны без bot-token");
        }
        Set<String> channels = new LinkedHashSet<>(config.discordChannelIds());
        Set<String> users = new LinkedHashSet<>(config.discordAllowedUserIds());
        Set<String> roles = new LinkedHashSet<>(config.discordAllowedRoleIds());
        if (!token.isEmpty() && users.isEmpty() && roles.isEmpty()) {
            logger.warn("Discord-бот: не настроен доступ — укажите allowed-user-ids и/или allowed-role-ids, иначе команды будут отклоняться");
        }
        DiscordBot bot = new DiscordBot(token, webhook, channels, users, roles, control, state, logger);
        discord = bot;
        bot.start();
    }

    private void notifyPanel(RemotePanel panel) {
        TelegramBot currentTelegram = telegram;
        if (currentTelegram != null) {
            currentTelegram.notifyPanel(panel);
        }
        DiscordBot currentDiscord = discord;
        if (currentDiscord != null) {
            currentDiscord.notifyPanel(panel);
        }
    }

    private Set<Long> parseLongIds(List<String> values, String path) {
        Set<Long> result = new LinkedHashSet<>();
        for (String value : values) {
            try {
                result.add(Long.parseLong(value.trim()));
            } catch (NumberFormatException e) {
                logger.warn("IV-ProxyBans: некорректный ID '{}' в {}", value, path);
            }
        }
        return result;
    }
}
