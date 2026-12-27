package ru.inkvortex.proxybans.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class ProtocolData {

    private static final String RESOURCE = "protocol-data.json";
    private static final Map<Integer, ProtocolData> BY_PROTOCOL = load();

    private final int protocol;
    private final String name;
    private final Map<String, Integer> clientbound;
    private final Map<String, Integer> serverbound;
    private final Map<String, Integer> items;
    private final Map<String, Integer> components;
    private final boolean legacySlot;
    private final boolean byteCount;

    private ProtocolData(int protocol, String name, Map<String, Integer> clientbound,
                         Map<String, Integer> serverbound, Map<String, Integer> items,
                         Map<String, Integer> components, boolean legacySlot, boolean byteCount) {
        this.protocol = protocol;
        this.name = name;
        this.clientbound = clientbound;
        this.serverbound = serverbound;
        this.items = items;
        this.components = components;
        this.legacySlot = legacySlot;
        this.byteCount = byteCount;
    }

    public static ProtocolData forProtocol(int protocol) {
        return BY_PROTOCOL.get(protocol);
    }

    public int protocol() {
        return protocol;
    }

    public String name() {
        return name;
    }

    public int clientboundId(String packet) {
        return clientbound.getOrDefault(packet, -1);
    }

    public int serverboundId(String packet) {
        return serverbound.getOrDefault(packet, -1);
    }

    public boolean hasItem(String icon) {
        return icon != null && items.containsKey(icon.trim().toLowerCase(Locale.ROOT));
    }

    public int itemId(String icon) {
        String key = icon == null ? "" : icon.trim().toLowerCase(Locale.ROOT);
        Integer id = items.get(key);
        if (id == null) {
            id = items.get("paper");
        }
        return id == null ? -1 : id;
    }

    public int componentId(String component) {
        return components.getOrDefault(component, -1);
    }

    public boolean legacySlot() {
        return legacySlot;
    }

    public boolean byteCount() {
        return byteCount;
    }

    private static Map<Integer, ProtocolData> load() {
        Map<Integer, ProtocolData> result = new HashMap<>();
        try (InputStream in = ProtocolData.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return Map.of();
            }
            JsonElement parsed = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return Map.of();
            }
            for (Map.Entry<String, JsonElement> entry : parsed.getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                int protocol = Integer.parseInt(entry.getKey());
                JsonObject object = entry.getValue().getAsJsonObject();
                result.put(protocol, new ProtocolData(
                        protocol,
                        string(object, "name"),
                        intMap(object, "clientbound"),
                        intMap(object, "serverbound"),
                        intMap(object, "items"),
                        intMap(object, "components"),
                        "legacy".equals(string(object, "slotFormat")),
                        "i8".equals(string(object, "countType"))
                ));
            }
        } catch (RuntimeException e) {
            return Map.of();
        } catch (Exception e) {
            return Map.of();
        }
        return Collections.unmodifiableMap(result);
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }

    private static Map<String, Integer> intMap(JsonObject object, String key) {
        Map<String, Integer> result = new HashMap<>();
        if (object.has(key) && object.get(key).isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject(key).entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    result.put(entry.getKey(), entry.getValue().getAsInt());
                }
            }
        }
        return Map.copyOf(result);
    }
}
