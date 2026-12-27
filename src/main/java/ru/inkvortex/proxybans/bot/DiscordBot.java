package ru.inkvortex.proxybans.bot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.util.AddressUtil;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class DiscordBot {

    private static final int MAX_ROWS = 5;
    private static final int MAX_BUTTONS_PER_ROW = 5;
    private static final int MAX_CONTENT = 2000;

    private final String token;
    private final String webhookUrl;
    private final Set<String> channelIds;
    private final Set<String> allowedUserIds;
    private final Set<String> allowedRoleIds;
    private final RemoteControlService control;
    private final PluginState state;
    private final Logger logger;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "IV-ProxyBans-Discord-Sender");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Long, PendingAction> awaitingTotp = new ConcurrentHashMap<>();
    private final DiscordClient client;
    private volatile boolean closed;
    private boolean startupPanelPosted;
    private boolean commandsRegistered;

    public DiscordBot(String token, String webhookUrl, Set<String> channelIds, Set<String> allowedUserIds,
                      Set<String> allowedRoleIds, RemoteControlService control, PluginState state, Logger logger) {
        this.token = token == null ? "" : token.trim();
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.channelIds = channelIds == null ? Set.of() : Set.copyOf(channelIds);
        this.allowedUserIds = allowedUserIds == null ? Set.of() : Set.copyOf(allowedUserIds);
        this.allowedRoleIds = allowedRoleIds == null ? Set.of() : Set.copyOf(allowedRoleIds);
        this.control = control;
        this.state = state;
        this.logger = logger;
        this.client = new DiscordClient(this.token, new DiscordClient.Handler() {
            @Override
            public void onReady(String applicationId, String username) {
                handleReady(applicationId, username);
            }

            @Override
            public void onInteraction(JsonObject interaction) {
                handleInteractionAsync(interaction);
            }
        }, logger);
    }

    public void start() {
        if (closed) {
            return;
        }
        if (token.isEmpty()) {
            if (!webhookUrl.isEmpty()) {
                logger.info("Discord: включён режим вебхука (только уведомления, без кнопок)");
            }
            return;
        }
        client.start();
    }

    public void close() {
        closed = true;
        client.close();
        sender.shutdownNow();
    }

    public void notifyPanel(RemotePanel panel) {
        if (closed || panel == null) {
            return;
        }
        if (!webhookUrl.isEmpty()) {
            submit(() -> postWebhook(panel.text()));
            return;
        }
        if (token.isEmpty()) {
            return;
        }
        for (String channelId : channelIds) {
            submit(() -> postChannel(channelId, panel));
        }
    }

    private void submit(Runnable task) {
        if (closed) {
            return;
        }
        try {
            sender.execute(task);
        } catch (RuntimeException ignored) {
        }
    }

    private void handleReady(String applicationId, String username) {
        if (closed) {
            return;
        }
        logger.info("Discord-бот запущен: {}", username);
        submit(() -> {
            if (closed) {
                return;
            }
            if (!commandsRegistered && registerCommands(applicationId)) {
                commandsRegistered = true;
            }
            if (!startupPanelPosted) {
                startupPanelPosted = true;
                if (!channelIds.isEmpty()) {
                    RemotePanel panel = control.mainPanel();
                    for (String channelId : channelIds) {
                        postChannel(channelId, panel);
                    }
                }
            }
        });
    }

    private void handleInteractionAsync(JsonObject interaction) {
        if (closed) {
            return;
        }
        submit(() -> handleInteraction(interaction));
    }

    private boolean registerCommands(String applicationId) {
        JsonArray commands = new JsonArray();
        commands.add(command("panel", "Открыть панель управления IV-ProxyBans"));
        commands.add(withOptions(command("info", "Карточка активного бана по нику или IP"),
                option("target", "Ник игрока или IP-адрес", true)));
        commands.add(withOptions(command("check", "Проверить активный бан по нику или IP"),
                option("target", "Ник игрока или IP-адрес", true)));
        commands.add(withOptions(command("history", "История наказаний по нику или IP"),
                option("target", "Ник игрока или IP-адрес", true)));
        commands.add(withOptions(command("ban", "Забанить игрока"),
                option("nick", "Ник игрока", true),
                option("reason", "Причина", false)));
        commands.add(withOptions(command("tempban", "Временно забанить игрока"),
                option("nick", "Ник игрока", true),
                option("duration", "Срок: 30m, 2h, 7d", true),
                option("reason", "Причина", false)));
        commands.add(withOptions(command("banip", "Забанить IP-адрес"),
                option("ip", "IP-адрес", true),
                option("reason", "Причина", false)));
        commands.add(withOptions(command("tempbanip", "Временно забанить IP-адрес"),
                option("ip", "IP-адрес", true),
                option("duration", "Срок: 30m, 2h, 7d", true),
                option("reason", "Причина", false)));
        commands.add(withOptions(command("unban", "Разбанить игрока"),
                option("nick", "Ник игрока", true)));
        commands.add(withOptions(command("unbanip", "Разбанить IP-адрес"),
                option("ip", "IP-адрес", true)));
        commands.add(withOptions(command("confirm", "Подтвердить действие кодом 2FA"),
                option("code", "6-значный код", true)));
        commands.add(command("cancel", "Отменить подтверждение действия"));
        JsonObject result = client.rest("PUT", "/applications/" + applicationId + "/commands", commands);
        if (result == null) {
            logger.warn("Не удалось зарегистрировать слеш-команды Discord (проверьте токен, права бота и доступность API)");
            return false;
        }
        return true;
    }

    private JsonObject command(String name, String description) {
        JsonObject object = new JsonObject();
        object.addProperty("name", name);
        object.addProperty("description", description);
        object.addProperty("type", 1);
        return object;
    }

    private JsonObject option(String name, String description, boolean required) {
        JsonObject object = new JsonObject();
        object.addProperty("name", name);
        object.addProperty("description", description);
        object.addProperty("type", 3);
        object.addProperty("required", required);
        return object;
    }

    private JsonObject withOptions(JsonObject command, JsonObject... options) {
        JsonArray array = new JsonArray();
        for (JsonObject option : options) {
            array.add(option);
        }
        command.add("options", array);
        return command;
    }

    private void handleInteraction(JsonObject interaction) {
        try {
            if (!interaction.has("id") || !interaction.has("token") || !interaction.has("type")
                    || !interaction.has("data") || !interaction.get("data").isJsonObject()) {
                return;
            }
            String interactionId = interaction.get("id").getAsString();
            String interactionToken = interaction.get("token").getAsString();
            int type = interaction.get("type").getAsInt();
            JsonObject data = interaction.getAsJsonObject("data");
            JsonObject user = resolveUser(interaction);
            if (user == null || !user.has("id")) {
                respondText(interactionId, interactionToken, "Не удалось определить пользователя Discord.");
                return;
            }
            String userIdText = user.get("id").getAsString();
            long userId = parseLong(userIdText, 0L);
            String username = user.has("username") && !user.get("username").isJsonNull()
                    ? user.get("username").getAsString() : "";
            String actor = username.isBlank() ? "Discord:" + userIdText : "Discord:@" + username;
            if (!isStaff(userIdText, resolveRoles(interaction))) {
                respondText(interactionId, interactionToken, "Недостаточно прав.");
                return;
            }
            if (type == 2) {
                handleApplicationCommand(interactionId, interactionToken, data, userId, actor);
            } else if (type == 3) {
                handleComponent(interactionId, interactionToken, data, userId, actor);
            } else {
                respondText(interactionId, interactionToken, "Неизвестное действие.");
            }
        } catch (RuntimeException e) {
            logger.warn("Ошибка обработки запроса Discord: {}", e.getClass().getSimpleName());
        }
    }

    private void handleApplicationCommand(String interactionId, String interactionToken, JsonObject data,
                                          long userId, String actor) {
        String name = data.has("name") ? data.get("name").getAsString().toLowerCase(Locale.ROOT) : "";
        Map<String, String> options = parseOptions(data);
        String target = optionOrEmpty(options, "target").trim();
        switch (name) {
            case "panel" -> respondPanel(interactionId, interactionToken, control.mainPanel());
            case "info", "check" -> {
                if (target.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /" + name + " <ник|IP>");
                    return;
                }
                respondPanel(interactionId, interactionToken, control.infoPanel(kind(target), target));
            }
            case "history" -> {
                if (target.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /history <ник|IP>");
                    return;
                }
                respondPanel(interactionId, interactionToken, control.historyPanel(kind(target), target, 1));
            }
            case "ban" -> {
                String nick = optionOrEmpty(options, "nick");
                if (nick.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /ban <ник> [причина]");
                    return;
                }
                beginBanCommand(interactionId, interactionToken, userId, actor, nick, "",
                        optionOrEmpty(options, "reason"), false, true, "players");
            }
            case "tempban" -> {
                String nick = optionOrEmpty(options, "nick");
                if (nick.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /tempban <ник> <срок> [причина]");
                    return;
                }
                beginBanCommand(interactionId, interactionToken, userId, actor, nick,
                        optionOrEmpty(options, "duration"), optionOrEmpty(options, "reason"), true, true, "players");
            }
            case "banip" -> {
                String ip = optionOrEmpty(options, "ip");
                if (ip.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /banip <IP> [причина]");
                    return;
                }
                beginBanCommand(interactionId, interactionToken, userId, actor, ip, "",
                        optionOrEmpty(options, "reason"), false, false, "ip");
            }
            case "tempbanip" -> {
                String ip = optionOrEmpty(options, "ip");
                if (ip.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /tempbanip <IP> <срок> [причина]");
                    return;
                }
                beginBanCommand(interactionId, interactionToken, userId, actor, ip,
                        optionOrEmpty(options, "duration"), optionOrEmpty(options, "reason"), true, false, "ip");
            }
            case "unban" -> {
                String nick = optionOrEmpty(options, "nick");
                if (nick.isEmpty()) {
                    respondText(interactionId, interactionToken, "Использование: /unban <ник>");
                    return;
                }
                beginCommandAction(interactionId, interactionToken, userId, actor,
                        RemoteAction.unbanPlayer(nick), "players");
            }
            case "unbanip" -> {
                String address = AddressUtil.normalize(optionOrEmpty(options, "ip"));
                if (address == null) {
                    respondText(interactionId, interactionToken, "Некорректный IP-адрес.");
                    return;
                }
                beginCommandAction(interactionId, interactionToken, userId, actor,
                        RemoteAction.unbanAddress(address), "ip");
            }
            case "confirm" -> handleConfirmCommand(interactionId, interactionToken, userId, actor,
                    optionOrEmpty(options, "code").trim());
            case "cancel" -> {
                awaitingTotp.remove(userId);
                respondText(interactionId, interactionToken, "Действие отменено.");
            }
            default -> respondText(interactionId, interactionToken, "Неизвестная команда. Используйте /panel.");
        }
    }

    private void handleConfirmCommand(String interactionId, String interactionToken, long userId, String actor, String code) {
        PendingAction pending = awaitingTotp.get(userId);
        if (pending == null) {
            respondText(interactionId, interactionToken, "Нет действия для подтверждения.");
            return;
        }
        if (!control.verifyTotp(code)) {
            respondText(interactionId, interactionToken, "Неверный код 2FA. Попробуйте ещё раз или отправьте /cancel.");
            return;
        }
        awaitingTotp.remove(userId);
        RemoteResult result = control.confirmAction(pending.id(), actor, userId);
        respondPanel(interactionId, interactionToken, control.resultPanel(result));
    }

    private void handleComponent(String interactionId, String interactionToken, JsonObject data, long userId, String actor) {
        String customId = data.has("custom_id") && !data.get("custom_id").isJsonNull()
                ? data.get("custom_id").getAsString() : "";
        if ("menu".equals(customId)) {
            respondUpdate(interactionId, interactionToken, control.mainPanel());
        } else if (customId.startsWith("sec:")) {
            String[] parts = customId.split(":", 3);
            int page = parts.length >= 3 ? parseInt(parts[2], 1) : 1;
            respondUpdate(interactionId, interactionToken,
                    control.sectionPanel(parts.length >= 2 ? parts[1] : "players", page));
        } else if (customId.startsWith("info:")) {
            String[] parts = customId.split(":", 3);
            if (parts.length >= 3) {
                respondUpdate(interactionId, interactionToken,
                        control.infoPanel(parts[1], RemoteControlService.decodeTarget(parts[2])));
            } else {
                respondText(interactionId, interactionToken, "Неизвестное действие.");
            }
        } else if (customId.startsWith("hist:")) {
            String[] parts = customId.split(":", 4);
            if (parts.length >= 4) {
                respondUpdate(interactionId, interactionToken, control.historyPanel(
                        parts[1],
                        RemoteControlService.decodeTarget(parts[2]),
                        parseInt(parts[3], 1)
                ));
            } else {
                respondText(interactionId, interactionToken, "Неизвестное действие.");
            }
        } else if (customId.startsWith("unban:")) {
            String[] parts = customId.split(":", 3);
            if (parts.length >= 3) {
                String target = RemoteControlService.decodeTarget(parts[2]);
                boolean address = "a".equals(parts[1]);
                RemoteAction action = address
                        ? RemoteAction.unbanAddress(target)
                        : RemoteAction.unbanPlayer(target);
                beginCommandAction(interactionId, interactionToken, userId, actor, action, address ? "ip" : "players");
            } else {
                respondText(interactionId, interactionToken, "Неизвестное действие.");
            }
        } else if (customId.startsWith("confirm:")) {
            String pendingId = customId.substring("confirm:".length());
            RemoteResult result = control.confirmAction(pendingId, actor, userId);
            respondUpdate(interactionId, interactionToken, control.resultPanel(result));
        } else if (customId.startsWith("cancel:")) {
            String pendingId = customId.substring("cancel:".length());
            clearAwaiting(userId, pendingId);
            control.cancelAction(pendingId, userId);
            respondUpdate(interactionId, interactionToken, control.mainPanel());
        } else if ("ban:new".equals(customId)) {
            respondText(interactionId, interactionToken, "Используйте слеш-команды /ban, /tempban, /banip или /tempbanip.");
        } else {
            respondText(interactionId, interactionToken, "Неизвестное действие.");
        }
    }

    private void beginBanCommand(String interactionId, String interactionToken, long userId, String actor,
                                 String target, String duration, String reason, boolean durationRequired,
                                 boolean expectNick, String backSection) {
        if (!expectNick && AddressUtil.normalize(target) == null) {
            respondText(interactionId, interactionToken, "Некорректный IP-адрес.");
            return;
        }
        try {
            RemoteAction action = control.createBanAction(target, duration, reason, durationRequired);
            boolean addressAction = action.type() == RemoteAction.Type.BAN_ADDRESS
                    || action.type() == RemoteAction.Type.TEMP_BAN_ADDRESS;
            if (!expectNick && !addressAction) {
                respondText(interactionId, interactionToken, "Некорректный IP-адрес.");
                return;
            }
            beginCommandAction(interactionId, interactionToken, userId, actor, action, backSection);
        } catch (IllegalArgumentException e) {
            respondText(interactionId, interactionToken,
                    e.getMessage() == null ? "Некорректные параметры." : e.getMessage());
        }
    }

    private void beginCommandAction(String interactionId, String interactionToken, long userId, String actor,
                                    RemoteAction action, String backSection) {
        ActionRequest request = control.requestAction(action, actor, "discord", userId, userId, backSection, 1);
        if (request.requiresTotp()) {
            awaitingTotp.put(userId, request.pending());
            respondPanel(interactionId, interactionToken, control.totpPromptPanel(request.pending()));
        } else {
            respondPanel(interactionId, interactionToken, request.confirmationPanel());
        }
    }

    private void clearAwaiting(long userId, String pendingId) {
        PendingAction pending = awaitingTotp.get(userId);
        if (pending != null && pending.id().equals(pendingId)) {
            awaitingTotp.remove(userId);
        }
    }

    private JsonObject resolveUser(JsonObject interaction) {
        if (interaction.has("member") && interaction.get("member").isJsonObject()) {
            JsonObject member = interaction.getAsJsonObject("member");
            if (member.has("user") && member.get("user").isJsonObject()) {
                return member.getAsJsonObject("user");
            }
        }
        if (interaction.has("user") && interaction.get("user").isJsonObject()) {
            return interaction.getAsJsonObject("user");
        }
        return null;
    }

    private Set<String> resolveRoles(JsonObject interaction) {
        Set<String> roles = new HashSet<>();
        if (interaction.has("member") && interaction.get("member").isJsonObject()) {
            JsonObject member = interaction.getAsJsonObject("member");
            if (member.has("roles") && member.get("roles").isJsonArray()) {
                for (JsonElement role : member.getAsJsonArray("roles")) {
                    if (role.isJsonPrimitive()) {
                        roles.add(role.getAsString());
                    }
                }
            }
        }
        return roles;
    }

    private boolean isStaff(String userId, Set<String> roles) {
        if (allowedUserIds.contains(userId)) {
            return true;
        }
        if (!allowedRoleIds.isEmpty()) {
            for (String role : roles) {
                if (allowedRoleIds.contains(role)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, String> parseOptions(JsonObject data) {
        Map<String, String> options = new HashMap<>();
        if (!data.has("options") || !data.get("options").isJsonArray()) {
            return options;
        }
        for (JsonElement element : data.getAsJsonArray("options")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject option = element.getAsJsonObject();
            if (!option.has("name") || !option.has("value")) {
                continue;
            }
            JsonElement value = option.get("value");
            if (value.isJsonPrimitive()) {
                options.put(option.get("name").getAsString(), value.getAsString());
            }
        }
        return options;
    }

    private String optionOrEmpty(Map<String, String> options, String key) {
        return options.getOrDefault(key, "");
    }

    private String kind(String target) {
        return AddressUtil.normalize(target) != null ? "a" : "p";
    }

    private void respondPanel(String interactionId, String interactionToken, RemotePanel panel) {
        sendCallback(interactionId, interactionToken, messageData(4, panel.text(), panel.rows(), true));
    }

    private void respondText(String interactionId, String interactionToken, String text) {
        sendCallback(interactionId, interactionToken, messageData(4, text, List.of(), true));
    }

    private void respondUpdate(String interactionId, String interactionToken, RemotePanel panel) {
        sendCallback(interactionId, interactionToken, messageData(7, panel.text(), panel.rows(), false));
    }

    private JsonObject messageData(int type, String content, List<List<RemotePanel.Button>> rows, boolean ephemeral) {
        JsonObject body = new JsonObject();
        body.addProperty("type", type);
        JsonObject data = new JsonObject();
        data.addProperty("content", limitText(content, MAX_CONTENT));
        data.add("components", components(rows));
        JsonObject allowed = new JsonObject();
        allowed.add("parse", new JsonArray());
        data.add("allowed_mentions", allowed);
        if (type == 4 && ephemeral) {
            data.addProperty("flags", 64);
        }
        body.add("data", data);
        return body;
    }

    private void sendCallback(String interactionId, String interactionToken, JsonObject body) {
        client.rest("POST", "/interactions/" + interactionId + "/" + interactionToken + "/callback", body);
    }

    private void postWebhook(String text) {
        JsonObject body = new JsonObject();
        body.addProperty("content", limitText(text, MAX_CONTENT));
        body.addProperty("username", "IV-ProxyBans");
        JsonObject allowed = new JsonObject();
        allowed.add("parse", new JsonArray());
        body.add("allowed_mentions", allowed);
        client.postWebhook(webhookUrl, body);
    }

    private void postChannel(String channelId, RemotePanel panel) {
        JsonObject body = new JsonObject();
        body.addProperty("content", limitText(panel.text(), MAX_CONTENT));
        JsonObject allowed = new JsonObject();
        allowed.add("parse", new JsonArray());
        body.add("allowed_mentions", allowed);
        JsonArray components = components(panel.rows());
        if (components.size() > 0) {
            body.add("components", components);
        }
        client.rest("POST", "/channels/" + channelId + "/messages", body);
    }

    private JsonArray components(List<List<RemotePanel.Button>> rows) {
        JsonArray result = new JsonArray();
        if (rows == null) {
            return result;
        }
        int rowCount = 0;
        for (List<RemotePanel.Button> row : rows) {
            if (rowCount >= MAX_ROWS) {
                break;
            }
            JsonArray buttons = new JsonArray();
            int buttonCount = 0;
            for (RemotePanel.Button button : row) {
                if (buttonCount >= MAX_BUTTONS_PER_ROW) {
                    break;
                }
                if (button.callbackData() == null || button.callbackData().length() > 100) {
                    continue;
                }
                JsonObject component = new JsonObject();
                component.addProperty("type", 2);
                component.addProperty("style", style(button.label()));
                component.addProperty("label", limitText(button.label(), 80));
                component.addProperty("custom_id", button.callbackData());
                buttons.add(component);
                buttonCount++;
            }
            if (buttonCount > 0) {
                JsonObject actionRow = new JsonObject();
                actionRow.addProperty("type", 1);
                actionRow.add("components", buttons);
                result.add(actionRow);
                rowCount++;
            }
        }
        return result;
    }

    private int style(String label) {
        if (label == null) {
            return 1;
        }
        return switch (label) {
            case "Подтвердить", "Разбанить" -> 3;
            case "Отмена", "В меню", "Назад", "Вперёд" -> 2;
            default -> 1;
        };
    }

    private long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String limitText(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max - 3) + "...";
    }
}
