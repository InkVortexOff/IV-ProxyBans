package ru.inkvortex.proxybans.bot;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class DiscordClient {

    public interface Handler {

        void onReady(String applicationId, String username);

        void onInteraction(JsonObject interaction);
    }

    private static final String API_BASE = "https://discord.com/api/v10";
    private static final int INTENTS = 4609;

    private final String token;
    private final Handler handler;
    private final Logger logger;
    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "IV-ProxyBans-Discord-Gateway");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicLong sequence = new AtomicLong(-1L);
    private volatile boolean running;
    private volatile WebSocket webSocket;
    private volatile String sessionId;
    private volatile String resumeGatewayUrl;
    private volatile String applicationId;
    private volatile boolean heartbeatAck = true;
    private volatile boolean invalidToken;
    private volatile boolean availabilityWarned;
    private volatile ScheduledFuture<?> heartbeatTask;
    private ScheduledFuture<?> reconnectTask;
    private int reconnectAttempts;

    public DiscordClient(String token, Handler handler, Logger logger) {
        this.token = token;
        this.handler = handler;
        this.logger = logger;
    }

    public void start() {
        if (running || token == null || token.isBlank()) {
            return;
        }
        running = true;
        scheduler.execute(this::connect);
    }

    public void close() {
        running = false;
        cancelHeartbeat();
        synchronized (this) {
            if (reconnectTask != null) {
                reconnectTask.cancel(false);
                reconnectTask = null;
            }
        }
        WebSocket socket = webSocket;
        webSocket = null;
        if (socket != null) {
            try {
                socket.abort();
            } catch (RuntimeException ignored) {
            }
        }
        scheduler.shutdownNow();
    }

    public boolean isRunning() {
        return running;
    }

    public String applicationId() {
        return applicationId;
    }

    public JsonObject rest(String method, String path, JsonElement body) {
        try {
            HttpResponse<String> response = http.send(
                    apiRequest(method, path, body).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() / 100 != 2) {
                return null;
            }
            String text = response.body();
            if (text == null || text.isBlank()) {
                return new JsonObject();
            }
            JsonElement parsed = JsonParser.parseString(text);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public boolean postWebhook(String url, JsonObject body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "IV-ProxyBans/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return response.statusCode() / 100 == 2;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private HttpRequest.Builder apiRequest(String method, String path, JsonElement body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(API_BASE + path))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bot " + token)
                .header("User-Agent", "DiscordBot (https://inkvortex.ru, 1.0)");
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return builder;
    }

    private void connect() {
        if (!running) {
            return;
        }
        WebSocket previous = webSocket;
        if (previous != null) {
            webSocket = null;
            try {
                previous.abort();
            } catch (RuntimeException ignored) {
            }
        }
        try {
            String url = null;
            if (sessionId != null && resumeGatewayUrl != null && !resumeGatewayUrl.isBlank()) {
                url = resumeGatewayUrl;
            } else {
                JsonObject gateway = rest("GET", "/gateway/bot", null);
                if (gateway != null && gateway.has("url") && !gateway.get("url").isJsonNull()) {
                    url = gateway.get("url").getAsString();
                }
            }
            if (url == null || url.isBlank()) {
                warnUnavailable();
                scheduleReconnect(0L);
                return;
            }
            URI uri = URI.create(url + "/?v=10&encoding=json");
            http.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .buildAsync(uri, new Connection())
                    .whenComplete((socket, error) -> {
                        if (error != null || socket == null) {
                            if (running) {
                                warnUnavailable();
                                scheduleReconnect(0L);
                            }
                            return;
                        }
                        if (!running || invalidToken) {
                            socket.abort();
                            return;
                        }
                        webSocket = socket;
                    });
        } catch (RuntimeException e) {
            scheduleReconnect(0L);
        }
    }

    private synchronized void scheduleReconnect(long delayMillis) {
        if (!running || invalidToken) {
            return;
        }
        if (reconnectTask != null && !reconnectTask.isDone()) {
            return;
        }
        long delay = delayMillis;
        if (delay <= 0L) {
            reconnectAttempts = Math.min(reconnectAttempts + 1, 10);
            delay = Math.min(30_000L, 1000L * (1L << Math.min(5, reconnectAttempts - 1)));
        }
        try {
            reconnectTask = scheduler.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
        }
    }

    private void warnUnavailable() {
        if (!availabilityWarned) {
            availabilityWarned = true;
            logger.warn("Discord API недоступен. Проверьте токен и доступность сервиса (в РФ Discord может быть заблокирован)");
        }
    }

    private void startHeartbeat(long intervalMillis) {
        cancelHeartbeat();
        heartbeatAck = true;
        try {
            heartbeatTask = scheduler.scheduleAtFixedRate(this::heartbeat, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
        }
    }

    private void cancelHeartbeat() {
        ScheduledFuture<?> task = heartbeatTask;
        heartbeatTask = null;
        if (task != null) {
            task.cancel(false);
        }
    }

    private void heartbeat() {
        WebSocket socket = webSocket;
        if (!running || socket == null) {
            return;
        }
        if (!heartbeatAck) {
            logger.warn("Discord: не получен ответ на heartbeat, переподключение");
            try {
                socket.abort();
            } catch (RuntimeException ignored) {
            }
            scheduleReconnect(1000L);
            return;
        }
        heartbeatAck = false;
        sendHeartbeat();
    }

    private void sendHeartbeat() {
        JsonObject payload = new JsonObject();
        payload.addProperty("op", 1);
        long seq = sequence.get();
        if (seq >= 0L) {
            payload.addProperty("d", seq);
        } else {
            payload.add("d", JsonNull.INSTANCE);
        }
        sendGateway(payload);
    }

    private void sendGateway(JsonObject payload) {
        WebSocket socket = webSocket;
        if (socket == null) {
            return;
        }
        try {
            socket.sendText(gson.toJson(payload), true).whenComplete((result, error) -> {
                if (error != null) {
                    scheduleReconnect(1000L);
                }
            });
        } catch (RuntimeException e) {
            scheduleReconnect(1000L);
        }
    }

    private void handlePayload(String raw) {
        JsonObject payload;
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                return;
            }
            payload = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        if (!payload.has("op") || payload.get("op").isJsonNull()) {
            return;
        }
        int op = payload.get("op").getAsInt();
        if (payload.has("s") && !payload.get("s").isJsonNull()) {
            sequence.set(payload.get("s").getAsLong());
        }
        switch (op) {
            case 10 -> handleHello(payload);
            case 11 -> heartbeatAck = true;
            case 1 -> sendHeartbeat();
            case 7 -> {
                WebSocket socket = webSocket;
                if (socket != null) {
                    try {
                        socket.sendClose(WebSocket.NORMAL_CLOSURE, "");
                    } catch (RuntimeException ignored) {
                    }
                }
                scheduleReconnect(1000L);
            }
            case 9 -> {
                JsonElement resumable = payload.get("d");
                boolean canResume = resumable != null && resumable.isJsonPrimitive() && resumable.getAsBoolean();
                sessionId = null;
                resumeGatewayUrl = null;
                sequence.set(-1L);
                scheduleReconnect(canResume ? 1000L : 3000L);
            }
            case 0 -> handleDispatch(payload);
            default -> {
            }
        }
    }

    private void handleHello(JsonObject payload) {
        if (!payload.has("d") || !payload.get("d").isJsonObject()) {
            return;
        }
        JsonObject hello = payload.getAsJsonObject("d");
        if (!hello.has("heartbeat_interval")) {
            return;
        }
        startHeartbeat(hello.get("heartbeat_interval").getAsLong());
        if (sessionId != null && resumeGatewayUrl != null) {
            JsonObject data = new JsonObject();
            data.addProperty("token", token);
            data.addProperty("session_id", sessionId);
            long seq = sequence.get();
            if (seq >= 0L) {
                data.addProperty("seq", seq);
            } else {
                data.add("seq", JsonNull.INSTANCE);
            }
            JsonObject resume = new JsonObject();
            resume.addProperty("op", 6);
            resume.add("d", data);
            sendGateway(resume);
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("token", token);
        data.addProperty("intents", INTENTS);
        JsonObject properties = new JsonObject();
        properties.addProperty("os", "linux");
        properties.addProperty("browser", "IV-ProxyBans");
        properties.addProperty("device", "IV-ProxyBans");
        data.add("properties", properties);
        JsonObject identify = new JsonObject();
        identify.addProperty("op", 2);
        identify.add("d", data);
        sendGateway(identify);
    }

    private void handleDispatch(JsonObject payload) {
        if (!payload.has("t") || payload.get("t").isJsonNull() || !payload.has("d") || !payload.get("d").isJsonObject()) {
            return;
        }
        String type = payload.get("t").getAsString();
        JsonObject data = payload.getAsJsonObject("d");
        if ("READY".equals(type)) {
            sessionId = data.has("session_id") && !data.get("session_id").isJsonNull()
                    ? data.get("session_id").getAsString() : null;
            resumeGatewayUrl = data.has("resume_gateway_url") && !data.get("resume_gateway_url").isJsonNull()
                    ? data.get("resume_gateway_url").getAsString() : null;
            JsonObject user = data.has("user") && data.get("user").isJsonObject()
                    ? data.getAsJsonObject("user") : null;
            String appId = null;
            if (data.has("application") && data.get("application").isJsonObject()
                    && data.getAsJsonObject("application").has("id")) {
                appId = data.getAsJsonObject("application").get("id").getAsString();
            } else if (user != null && user.has("id")) {
                appId = user.get("id").getAsString();
            }
            String username = user != null && user.has("username") ? user.get("username").getAsString() : "bot";
            applicationId = appId;
            invalidToken = false;
            availabilityWarned = false;
            synchronized (this) {
                reconnectAttempts = 0;
            }
            if (appId != null) {
                handler.onReady(appId, username);
            }
        } else if ("INTERACTION_CREATE".equals(type)) {
            handler.onInteraction(data);
        }
    }

    private final class Connection implements WebSocket.Listener {

        private final StringBuilder buffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket socket) {
            if (!running || invalidToken) {
                socket.abort();
                return;
            }
            webSocket = socket;
            socket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                try {
                    handlePayload(text);
                } catch (RuntimeException e) {
                    logger.warn("Ошибка обработки события Discord: {}", e.getClass().getSimpleName());
                }
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            handleDisconnect(socket, statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            handleDisconnect(socket, 0);
        }
    }

    private void handleDisconnect(WebSocket socket, int statusCode) {
        synchronized (this) {
            if (webSocket != null && webSocket != socket) {
                return;
            }
            if (webSocket == socket) {
                webSocket = null;
            }
        }
        cancelHeartbeat();
        if (!running) {
            return;
        }
        if (statusCode == 4004) {
            invalidToken = true;
            running = false;
            logger.error("Не удалось подключиться к Discord: неверный bot-token");
            return;
        }
        if (statusCode == 4010 || statusCode == 4011 || statusCode == 4012 || statusCode == 4013) {
            logger.error("Discord закрыл соединение с кодом {} (проверьте intents и версию шлюза)", statusCode);
        }
        scheduleReconnect(1000L);
    }
}
