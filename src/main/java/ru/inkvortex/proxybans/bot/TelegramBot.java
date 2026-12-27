package ru.inkvortex.proxybans.bot;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.util.AddressUtil;
import ru.inkvortex.proxybans.util.DurationUtil;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TelegramBot {

    private final String token;
    private final Set<Long> chatIds;
    private final Set<Long> allowedUserIds;
    private final RemoteControlService control;
    private final PluginState state;
    private final Logger logger;
    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "IV-ProxyBans-Telegram-Sender");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, PendingAction> awaitingTotp = new ConcurrentHashMap<>();
    private volatile boolean running;
    private Thread pollThread;
    private long updateOffset;

    public TelegramBot(String token, Set<Long> chatIds, Set<Long> allowedUserIds,
                       RemoteControlService control, PluginState state, Logger logger) {
        this.token = token;
        this.chatIds = chatIds;
        this.allowedUserIds = allowedUserIds;
        this.control = control;
        this.state = state;
        this.logger = logger;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        pollThread = new Thread(this::pollLoop, "IV-ProxyBans-Telegram");
        pollThread.setDaemon(true);
        pollThread.start();
        sender.execute(() -> {
            if (fetchMe()) {
                for (Long chatId : chatIds) {
                    sendPanel(chatId, control.mainPanel());
                }
            }
        });
    }

    public void close() {
        running = false;
        if (pollThread != null) {
            pollThread.interrupt();
        }
        sender.shutdownNow();
    }

    public void notifyPanel(RemotePanel panel) {
        if (!running) {
            return;
        }
        for (Long chatId : chatIds) {
            sender.execute(() -> sendPanel(chatId, panel));
        }
    }

    private boolean fetchMe() {
        JsonObject response = call("getMe", new JsonObject());
        if (response == null) {
            logger.warn("Telegram API недоступен. Проверьте токен и доступность сервиса (в РФ Telegram может быть заблокирован)");
            return false;
        }
        if (response.has("result") && response.get("result").isJsonObject()) {
            JsonObject result = response.getAsJsonObject("result");
            String username = result.has("username") ? result.get("username").getAsString() : "bot";
            logger.info("Telegram-бот запущен: @{}", username);
        }
        return true;
    }

    private void pollLoop() {
        boolean failureLogged = false;
        long backoff = 2000L;
        while (running) {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("offset", updateOffset);
                body.addProperty("timeout", 15);
                JsonArray allowed = new JsonArray();
                allowed.add("message");
                allowed.add("callback_query");
                body.add("allowed_updates", allowed);
                JsonObject response = call("getUpdates", body);
                if (response == null) {
                    if (!running) {
                        return;
                    }
                    if (!failureLogged) {
                        logger.warn("Не удалось получить обновления Telegram. Бот продолжит попытки (в РФ сервис может быть недоступен)");
                        failureLogged = true;
                    }
                    sleep(backoff);
                    backoff = Math.min(30_000L, backoff * 2L);
                    continue;
                }
                failureLogged = false;
                backoff = 2000L;
                JsonArray result = response.getAsJsonArray("result");
                if (result == null) {
                    continue;
                }
                for (JsonElement element : result) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject update = element.getAsJsonObject();
                    if (update.has("update_id")) {
                        long id = update.get("update_id").getAsLong();
                        if (id >= updateOffset) {
                            updateOffset = id + 1L;
                        }
                    }
                    if (update.has("callback_query") && update.get("callback_query").isJsonObject()) {
                        handleCallback(update.getAsJsonObject("callback_query"));
                    } else if (update.has("message") && update.get("message").isJsonObject()) {
                        handleMessage(update.getAsJsonObject("message"));
                    }
                }
            } catch (RuntimeException e) {
                if (!failureLogged) {
                    logger.warn("Ошибка обработки Telegram-обновлений: {}", e.getClass().getSimpleName());
                    failureLogged = true;
                }
                sleep(2000L);
            }
        }
    }

    private void handleMessage(JsonObject message) {
        JsonObject from = message.getAsJsonObject("from");
        JsonObject chat = message.getAsJsonObject("chat");
        if (from == null || chat == null || !message.has("text")) {
            return;
        }
        long userId = from.get("id").getAsLong();
        long chatId = chat.get("id").getAsLong();
        boolean privateChat = chat.has("type") && "private".equals(chat.get("type").getAsString());
        if (!isAllowedUser(userId, privateChat)) {
            return;
        }
        String username = from.has("username") ? from.get("username").getAsString() : "";
        String actor = actorName(username, userId);
        String text = message.get("text").getAsString().trim();
        if (text.startsWith("/")) {
            handleCommand(chatId, userId, actor, text);
            return;
        }
        PendingAction pending = awaitingTotp.get(key(userId, chatId));
        if (pending != null) {
            if (!control.verifyTotp(text)) {
                sendText(chatId, "Неверный код 2FA. Попробуйте ещё раз или отправьте /cancel.");
                return;
            }
            awaitingTotp.remove(key(userId, chatId));
            RemoteResult result = control.confirmAction(pending.id(), actor, userId);
            sendPanel(chatId, control.resultPanel(result));
        }
    }

    private void handleCommand(long chatId, long userId, String actor, String text) {
        String[] parts = text.split("\\s+", 2);
        String command = parts[0].toLowerCase(Locale.ROOT);
        int at = command.indexOf('@');
        if (at > 0) {
            command = command.substring(0, at);
        }
        String rest = parts.length > 1 ? parts[1].trim() : "";
        String[] args = rest.isEmpty() ? new String[0] : rest.split("\\s+");
        switch (command) {
            case "/start", "/panel", "/menu" -> sendPanel(chatId, control.mainPanel());
            case "/help" -> sendText(chatId, helpText());
            case "/cancel" -> {
                awaitingTotp.remove(key(userId, chatId));
                sendText(chatId, "Действие отменено.");
            }
            case "/confirm" -> {
                PendingAction pending = awaitingTotp.get(key(userId, chatId));
                if (pending == null) {
                    sendText(chatId, "Нет действия для подтверждения.");
                    return;
                }
                String code = args.length > 0 ? args[0] : "";
                if (!control.verifyTotp(code)) {
                    sendText(chatId, "Неверный код 2FA.");
                    return;
                }
                awaitingTotp.remove(key(userId, chatId));
                RemoteResult result = control.confirmAction(pending.id(), actor, userId);
                sendPanel(chatId, control.resultPanel(result));
            }
            case "/info" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /info <ник|IP>");
                    return;
                }
                String target = args[0];
                String type = AddressUtil.normalize(target) != null ? "a" : "p";
                sendPanel(chatId, control.infoPanel(type, target));
            }
            case "/check" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /check <ник|IP>");
                    return;
                }
                String target = args[0];
                String type = AddressUtil.normalize(target) != null ? "a" : "p";
                sendPanel(chatId, control.infoPanel(type, target));
            }
            case "/history" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /history <ник|IP>");
                    return;
                }
                String target = args[0];
                String type = AddressUtil.normalize(target) != null ? "a" : "p";
                sendPanel(chatId, control.historyPanel(type, target, 1));
            }
            case "/ban" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /ban <ник> [причина]");
                    return;
                }
                requestFromCommand(chatId, userId, actor, args[0], "", join(args, 1), false, true, "players");
            }
            case "/tempban" -> {
                if (args.length < 2) {
                    sendText(chatId, "Использование: /tempban <ник> <срок> [причина]");
                    return;
                }
                requestFromCommand(chatId, userId, actor, args[0], args[1], join(args, 2), true, true, "players");
            }
            case "/banip" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /banip <IP> [причина]");
                    return;
                }
                requestFromCommand(chatId, userId, actor, args[0], "", join(args, 1), false, false, "ip");
            }
            case "/tempbanip" -> {
                if (args.length < 2) {
                    sendText(chatId, "Использование: /tempbanip <IP> <срок> [причина]");
                    return;
                }
                requestFromCommand(chatId, userId, actor, args[0], args[1], join(args, 2), true, false, "ip");
            }
            case "/unban" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /unban <ник>");
                    return;
                }
                beginAction(chatId, userId, actor, RemoteAction.unbanPlayer(args[0]), "players", false, null);
            }
            case "/unbanip" -> {
                if (args.length == 0) {
                    sendText(chatId, "Использование: /unbanip <IP>");
                    return;
                }
                String address = AddressUtil.normalize(args[0]);
                if (address == null) {
                    sendText(chatId, "Некорректный IP-адрес.");
                    return;
                }
                beginAction(chatId, userId, actor, RemoteAction.unbanAddress(address), "ip", false, null);
            }
            default -> sendText(chatId, "Неизвестная команда. Отправьте /help.");
        }
    }

    private void requestFromCommand(long chatId, long userId, String actor, String target, String duration,
                                    String reason, boolean durationRequired, boolean expectNick, String backSection) {
        if (expectNick) {
            if (!"players".equals(backSection) && AddressUtil.normalize(target) == null) {
                sendText(chatId, "Некорректный IP-адрес.");
                return;
            }
        } else if (AddressUtil.normalize(target) == null) {
            sendText(chatId, "Некорректный IP-адрес.");
            return;
        }
        try {
            RemoteAction action = control.createBanAction(target, duration, reason, durationRequired);
            boolean addressAction = action.type() == RemoteAction.Type.BAN_ADDRESS
                    || action.type() == RemoteAction.Type.TEMP_BAN_ADDRESS;
            if (!expectNick && !addressAction) {
                sendText(chatId, "Некорректный IP-адрес.");
                return;
            }
            beginAction(chatId, userId, actor, action, backSection, false, null);
        } catch (IllegalArgumentException e) {
            sendText(chatId, e.getMessage());
        }
    }

    private void handleCallback(JsonObject callback) {
        String callbackId = callback.get("id").getAsString();
        JsonObject from = callback.getAsJsonObject("from");
        JsonObject message = callback.has("message") && callback.get("message").isJsonObject()
                ? callback.getAsJsonObject("message") : null;
        if (from == null || message == null || !callback.has("data")) {
            answerCallback(callbackId, "Некорректное действие.");
            return;
        }
        long userId = from.get("id").getAsLong();
        JsonObject chat = message.getAsJsonObject("chat");
        long chatId = chat.get("id").getAsLong();
        int messageId = message.get("message_id").getAsInt();
        boolean privateChat = chat.has("type") && "private".equals(chat.get("type").getAsString());
        if (!isAllowedUser(userId, privateChat)) {
            answerCallback(callbackId, "Недостаточно прав.");
            return;
        }
        String username = from.has("username") ? from.get("username").getAsString() : "";
        String actor = actorName(username, userId);
        String data = callback.get("data").getAsString();
        if ("menu".equals(data)) {
            editPanel(chatId, messageId, control.mainPanel());
            answerCallback(callbackId, null);
        } else if (data.startsWith("sec:")) {
            String[] parts = data.split(":", 3);
            int page = parts.length >= 3 ? parseInt(parts[2], 1) : 1;
            editPanel(chatId, messageId, control.sectionPanel(parts.length >= 2 ? parts[1] : "players", page));
            answerCallback(callbackId, null);
        } else if (data.startsWith("info:")) {
            String[] parts = data.split(":", 3);
            if (parts.length >= 3) {
                editPanel(chatId, messageId, control.infoPanel(parts[1], RemoteControlService.decodeTarget(parts[2])));
            }
            answerCallback(callbackId, null);
        } else if (data.startsWith("hist:")) {
            String[] parts = data.split(":", 4);
            if (parts.length >= 4) {
                editPanel(chatId, messageId, control.historyPanel(
                        parts[1],
                        RemoteControlService.decodeTarget(parts[2]),
                        parseInt(parts[3], 1)
                ));
            }
            answerCallback(callbackId, null);
        } else if (data.startsWith("unban:")) {
            String[] parts = data.split(":", 3);
            if (parts.length >= 3) {
                String target = RemoteControlService.decodeTarget(parts[2]);
                RemoteAction action = "a".equals(parts[1])
                        ? RemoteAction.unbanAddress(target)
                        : RemoteAction.unbanPlayer(target);
                beginAction(chatId, userId, actor, action, "a".equals(parts[1]) ? "ip" : "players",
                        true, messageId);
            }
            answerCallback(callbackId, null);
        } else if (data.startsWith("confirm:")) {
            String pendingId = data.substring("confirm:".length());
            RemoteResult result = control.confirmAction(pendingId, actor, userId);
            editPanel(chatId, messageId, control.resultPanel(result));
            answerCallback(callbackId, result.success() ? null : result.text());
        } else if (data.startsWith("cancel:")) {
            String pendingId = data.substring("cancel:".length());
            clearAwaiting(userId, pendingId);
            control.cancelAction(pendingId, userId);
            editPanel(chatId, messageId, control.mainPanel());
            answerCallback(callbackId, "Отменено");
        } else if ("ban:new".equals(data)) {
            answerCallback(callbackId, "Используйте /ban, /tempban, /banip или /tempbanip");
        } else {
            answerCallback(callbackId, "Неизвестное действие.");
        }
    }

    private void beginAction(long chatId, long userId, String actor, RemoteAction action,
                             String backSection, boolean edit, Integer messageId) {
        ActionRequest request = control.requestAction(action, actor, "telegram", chatId, userId, backSection, 1);
        RemotePanel panel;
        if (request.requiresTotp()) {
            awaitingTotp.put(key(userId, chatId), request.pending());
            panel = control.totpPromptPanel(request.pending());
        } else {
            panel = request.confirmationPanel();
        }
        if (edit && messageId != null) {
            editPanel(chatId, messageId, panel);
        } else {
            sendPanel(chatId, panel);
        }
    }

    private void clearAwaiting(long userId, String pendingId) {
        awaitingTotp.entrySet().removeIf(entry -> entry.getKey().startsWith(userId + ":")
                && entry.getValue().id().equals(pendingId));
    }

    private boolean isAllowedUser(long userId, boolean privateChat) {
        if (!allowedUserIds.isEmpty()) {
            return allowedUserIds.contains(userId);
        }
        return privateChat && chatIds.contains(userId);
    }

    private String actorName(String username, long userId) {
        return username == null || username.isBlank() ? "Telegram:" + userId : "Telegram:@" + username;
    }

    private String key(long userId, long chatId) {
        return userId + ":" + chatId;
    }

    private int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String join(String[] args, int from) {
        if (args.length <= from) {
            return "";
        }
        return String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    private String helpText() {
        return "IV-ProxyBans — команды Telegram-бота:\n"
                + "/panel — открыть панель с кнопками\n"
                + "/info <ник|IP> — карточка бана\n"
                + "/check <ник|IP> — проверить бан\n"
                + "/history <ник|IP> — история\n"
                + "/ban <ник> [причина]\n"
                + "/tempban <ник> <срок> [причина]\n"
                + "/banip <IP> [причина]\n"
                + "/tempbanip <IP> <срок> [причина]\n"
                + "/unban <ник>\n"
                + "/unbanip <IP>\n"
                + "/cancel — отменить подтверждение\n"
                + "Опасные действия требуют подтверждения (2FA-код или кнопка).";
    }

    private void sendPanel(long chatId, RemotePanel panel) {
        JsonObject body = new JsonObject();
        body.addProperty("chat_id", chatId);
        body.addProperty("text", limitText(panel.text(), 4000));
        body.addProperty("disable_web_page_preview", true);
        if (!panel.rows().isEmpty()) {
            body.add("reply_markup", inlineKeyboard(panel));
        }
        call("sendMessage", body);
    }

    private void editPanel(long chatId, int messageId, RemotePanel panel) {
        JsonObject body = new JsonObject();
        body.addProperty("chat_id", chatId);
        body.addProperty("message_id", messageId);
        body.addProperty("text", limitText(panel.text(), 4000));
        body.addProperty("disable_web_page_preview", true);
        if (!panel.rows().isEmpty()) {
            body.add("reply_markup", inlineKeyboard(panel));
        }
        call("editMessageText", body);
    }

    private void sendText(long chatId, String text) {
        JsonObject body = new JsonObject();
        body.addProperty("chat_id", chatId);
        body.addProperty("text", limitText(text, 4000));
        call("sendMessage", body);
    }

    private JsonObject inlineKeyboard(RemotePanel panel) {
        JsonObject markup = new JsonObject();
        JsonArray keyboard = new JsonArray();
        for (List<RemotePanel.Button> row : panel.rows()) {
            JsonArray buttons = new JsonArray();
            for (RemotePanel.Button button : row) {
                byte[] data = button.callbackData().getBytes(StandardCharsets.UTF_8);
                if (data.length > 64) {
                    continue;
                }
                JsonObject object = new JsonObject();
                object.addProperty("text", limitText(button.label(), 64));
                object.addProperty("callback_data", button.callbackData());
                buttons.add(object);
            }
            if (!buttons.isEmpty()) {
                keyboard.add(buttons);
            }
        }
        markup.add("inline_keyboard", keyboard);
        return markup;
    }

    private void answerCallback(String callbackId, String text) {
        JsonObject body = new JsonObject();
        body.addProperty("callback_query_id", callbackId);
        if (text != null && !text.isBlank()) {
            body.addProperty("text", limitText(text, 180));
        }
        call("answerCallbackQuery", body);
    }

    private JsonObject call(String method, JsonObject body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + token + "/" + method))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                return null;
            }
            JsonElement parsed = JsonParser.parseString(response.body());
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject json = parsed.getAsJsonObject();
            if (json.has("ok") && json.get("ok").getAsBoolean()) {
                return json;
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private String limitText(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max - 3) + "...";
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
