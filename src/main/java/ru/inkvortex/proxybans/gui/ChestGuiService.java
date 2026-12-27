package ru.inkvortex.proxybans.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import com.velocitypowered.proxy.connection.MinecraftSessionHandler;
import com.velocitypowered.proxy.connection.client.ClientPlaySessionHandler;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.StateRegistry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.menu.ChestMenuService;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ChestGuiService {

    private static final int SIZE = 54;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Field SESSION_PLAYER_FIELD = resolvePlayerField();
    private static volatile ChestGuiService instance;

    private final ChestMenuService menu;
    private final PluginState state;
    private final Logger logger;
    private final Set<Integer> supportedProtocols;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public ChestGuiService(ChestMenuService menu, PluginState state, Logger logger) {
        this.menu = menu;
        this.state = state;
        this.logger = logger;
        this.supportedProtocols = ProtocolInstaller.install(logger);
        if (this.supportedProtocols.isEmpty()) {
            logger.warn("IV-ProxyBans: пакетное chest-меню недоступно — /proxybanmenu останется в чате");
        } else {
            logger.info("IV-ProxyBans: пакетное chest-меню доступно для {} версий протокола", this.supportedProtocols.size());
        }
        instance = this;
    }

    public boolean supports(Player player) {
        return player != null && supportedProtocols.contains(player.getProtocolVersion().getProtocol());
    }

    public boolean openMain(Player player) {
        if (!canOpen(player)) {
            return false;
        }
        return openPanel(player, menu.buildMainPanel());
    }

    public boolean openSection(Player player, String section, int page) {
        if (!canOpen(player)) {
            return false;
        }
        return openPanel(player, menu.buildSectionPanel(section, page));
    }

    public void clearPlayer(UUID uuid) {
        if (uuid != null) {
            sessions.remove(uuid);
        }
    }

    private boolean canOpen(Player player) {
        return player != null && menu.chestEnabled() && menu.canUse(player) && supports(player);
    }

    private boolean openPanel(Player player, JsonObject panel) {
        RenderedPanel rendered = render(player, panel);
        if (!send(player, new GuiPackets.ClientboundOpenWindow(GuiPackets.WINDOW_ID, GuiPackets.CHEST_6_ROWS_TYPE, rendered.title()))) {
            return false;
        }
        Session session = new Session(panel, rendered.actions(), 1);
        sessions.put(player.getUniqueId(), session);
        sendSlots(player, session, rendered);
        sendCursor(player, session.stateId);
        return true;
    }

    private void onClick(Player player, int slot) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        if (!menu.canUse(player)) {
            sessions.remove(player.getUniqueId());
            send(player, new GuiPackets.ClientboundCloseWindow(GuiPackets.WINDOW_ID));
            return;
        }
        String action = slot >= 0 && slot < SIZE ? session.actions.get(slot) : null;
        if (action == null) {
            refresh(player, session, session.panel);
            return;
        }
        if ("close".equals(action)) {
            sessions.remove(player.getUniqueId());
            send(player, new GuiPackets.ClientboundCloseWindow(GuiPackets.WINDOW_ID));
            return;
        }
        JsonObject next = menu.handleAction(player, action);
        if (next == null) {
            refresh(player, session, session.panel);
            return;
        }
        refresh(player, session, next);
    }

    private void refresh(Player player, Session session, JsonObject panel) {
        RenderedPanel rendered = render(player, panel);
        session.panel = panel;
        session.actions = rendered.actions();
        session.stateId++;
        sendSlots(player, session, rendered);
        sendCursor(player, session.stateId);
    }

    private void sendSlots(Player player, Session session, RenderedPanel rendered) {
        for (int slot = 0; slot < SIZE; slot++) {
            SlotData data = rendered.slots().getOrDefault(slot, SlotData.EMPTY);
            send(player, new GuiPackets.ClientboundSetSlot(GuiPackets.WINDOW_ID, session.stateId, slot, data));
        }
    }

    private void sendCursor(Player player, int stateId) {
        ProtocolData data = ProtocolData.forProtocol(player.getProtocolVersion().getProtocol());
        if (data != null && data.clientboundId("set_cursor_item") >= 0) {
            send(player, new GuiPackets.ClientboundSetCursorItem(SlotData.EMPTY));
        } else {
            send(player, new GuiPackets.ClientboundSetSlot(GuiPackets.WINDOW_ID, stateId, -1, SlotData.EMPTY));
        }
    }

    private RenderedPanel render(Player player, JsonObject panel) {
        ProtocolVersion version = player.getProtocolVersion();
        ProtocolData data = ProtocolData.forProtocol(version.getProtocol());
        Component title = style(LEGACY.deserialize(string(panel, "title")));
        Map<Integer, SlotData> slots = new HashMap<>();
        Map<Integer, String> actions = new HashMap<>();
        if (panel.has("items") && panel.get("items").isJsonArray()) {
            for (JsonElement element : panel.getAsJsonArray("items")) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject entry = element.getAsJsonObject();
                int slot = integer(entry, "slot", -1);
                if (slot < 0 || slot >= SIZE) {
                    continue;
                }
                String icon = normalizeIcon(string(entry, "icon"), data);
                int amount = Math.max(1, Math.min(64, integer(entry, "amount", 1)));
                String displayText = string(entry, "display");
                Component display = displayText.isEmpty() ? null : style(LEGACY.deserialize(displayText));
                List<Component> lore = new ArrayList<>();
                if (entry.has("lore") && entry.get("lore").isJsonArray()) {
                    for (JsonElement line : entry.getAsJsonArray("lore")) {
                        if (line.isJsonPrimitive()) {
                            String value = line.getAsString();
                            if (!value.isEmpty()) {
                                lore.add(style(LEGACY.deserialize(value)));
                            }
                        }
                    }
                }
                slots.put(slot, new SlotData(icon, amount, display, lore,
                        string(entry, "headName"), string(entry, "headUuid")));
                String action = string(entry, "action");
                if (!action.isEmpty()) {
                    actions.put(slot, action);
                }
            }
        }
        return new RenderedPanel(title, slots, actions);
    }

    private String normalizeIcon(String icon, ProtocolData data) {
        String value = icon == null ? "" : icon.trim().toLowerCase(Locale.ROOT);
        if (data != null && data.hasItem(value)) {
            return value;
        }
        return "paper";
    }

    private Component style(Component component) {
        return component.decoration(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private boolean send(Player player, MinecraftPacket packet) {
        if (!(player instanceof ConnectedPlayer connected)) {
            return false;
        }
        MinecraftConnection connection = connected.getConnection();
        if (connection == null || connection.isClosed() || connection.getState() != StateRegistry.PLAY) {
            return false;
        }
        try {
            return connection.write(packet) != null;
        } catch (RuntimeException e) {
            logger.warn("Не удалось отправить пакет chest-меню: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public static boolean handleWindowClick(MinecraftSessionHandler handler, int windowId, int slot) {
        if (windowId != GuiPackets.WINDOW_ID) {
            return false;
        }
        ChestGuiService service = instance;
        if (service != null) {
            Player player = playerOf(handler);
            if (player != null) {
                try {
                    service.onClick(player, slot);
                } catch (RuntimeException e) {
                    service.logger.warn("Ошибка обработки клика chest-меню: {}", e.getClass().getSimpleName());
                }
            }
        }
        return true;
    }

    public static boolean handleWindowClose(MinecraftSessionHandler handler, int windowId) {
        if (windowId != GuiPackets.WINDOW_ID) {
            return false;
        }
        ChestGuiService service = instance;
        if (service != null) {
            Player player = playerOf(handler);
            if (player != null) {
                service.sessions.remove(player.getUniqueId());
            }
        }
        return true;
    }

    private static Field resolvePlayerField() {
        try {
            Field field = ClientPlaySessionHandler.class.getDeclaredField("player");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Player playerOf(MinecraftSessionHandler handler) {
        if (!(handler instanceof ClientPlaySessionHandler) || SESSION_PLAYER_FIELD == null) {
            return null;
        }
        try {
            Object value = SESSION_PLAYER_FIELD.get(handler);
            return value instanceof Player player ? player : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private String string(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }

    private int integer(JsonObject object, String key, int fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return object.get(key).getAsInt();
        } catch (NumberFormatException | UnsupportedOperationException e) {
            return fallback;
        }
    }

    private static final class Session {

        private JsonObject panel;
        private Map<Integer, String> actions;
        private int stateId;

        private Session(JsonObject panel, Map<Integer, String> actions, int stateId) {
            this.panel = panel;
            this.actions = actions;
            this.stateId = stateId;
        }
    }

    private record RenderedPanel(Component title, Map<Integer, SlotData> slots, Map<Integer, String> actions) {
    }
}
