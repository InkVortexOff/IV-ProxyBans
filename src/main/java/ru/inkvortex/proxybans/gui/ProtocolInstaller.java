package ru.inkvortex.proxybans.gui;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import com.velocitypowered.proxy.protocol.StateRegistry;
import io.netty.util.collection.IntObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

public final class ProtocolInstaller {

    private static final Field ID_SUPPLIER_FIELD = registryField("packetIdToSupplier");
    private static final Field CLASS_ID_FIELD = registryField("packetClassToId");

    private ProtocolInstaller() {
    }

    public static Set<Integer> install(Logger logger) {
        Set<Integer> installed = new HashSet<>();
        if (ID_SUPPLIER_FIELD == null || CLASS_ID_FIELD == null) {
            logger.warn("IV-ProxyBans: внутренние поля реестра пакетов Velocity не найдены — chest-меню в пакетном режиме недоступно");
            return installed;
        }
        for (ProtocolVersion version : ProtocolVersion.SUPPORTED_VERSIONS) {
            int protocol = version.getProtocol();
            ProtocolData data = ProtocolData.forProtocol(protocol);
            if (data == null) {
                continue;
            }
            try {
                Object clientbound = StateRegistry.PLAY.getProtocolRegistry(ProtocolUtils.Direction.CLIENTBOUND, version);
                Object serverbound = StateRegistry.PLAY.getProtocolRegistry(ProtocolUtils.Direction.SERVERBOUND, version);
                if (clientbound == null || serverbound == null) {
                    continue;
                }
                List<Binding> clientBindings = clientBindings(data);
                List<Binding> serverBindings = serverBindings(data);
                if (clientBindings.isEmpty() || serverBindings.isEmpty()) {
                    continue;
                }
                if (allInstalled(clientbound, clientBindings) && allInstalled(serverbound, serverBindings)) {
                    installed.add(protocol);
                    continue;
                }
                if (!canInstall(clientbound, clientBindings) || !canInstall(serverbound, serverBindings)) {
                    logger.warn("IV-ProxyBans: пакетное chest-меню недоступно для протокола {} ({}) — ID заняты", protocol, version);
                    continue;
                }
                apply(clientbound, clientBindings);
                apply(serverbound, serverBindings);
                installed.add(protocol);
            } catch (ReflectiveOperationException | RuntimeException e) {
                logger.warn("IV-ProxyBans: не удалось зарегистрировать пакеты chest-меню для протокола {}: {}", protocol, e.getClass().getSimpleName());
            }
        }
        return installed;
    }

    private static Field registryField(String name) {
        try {
            Class<?> registryClass = Class.forName("com.velocitypowered.proxy.protocol.StateRegistry$PacketRegistry$ProtocolRegistry");
            Field field = registryClass.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static List<Binding> clientBindings(ProtocolData data) {
        List<Binding> bindings = new ArrayList<>();
        addBinding(bindings, data.clientboundId("open_window"), GuiPackets.ClientboundOpenWindow.class, GuiPackets.ClientboundOpenWindow::new);
        addBinding(bindings, data.clientboundId("set_slot"), GuiPackets.ClientboundSetSlot.class, GuiPackets.ClientboundSetSlot::new);
        addBinding(bindings, data.clientboundId("close_window"), GuiPackets.ClientboundCloseWindow.class, GuiPackets.ClientboundCloseWindow::new);
        if (data.clientboundId("set_cursor_item") >= 0) {
            addBinding(bindings, data.clientboundId("set_cursor_item"), GuiPackets.ClientboundSetCursorItem.class, GuiPackets.ClientboundSetCursorItem::new);
        }
        return bindings;
    }

    private static List<Binding> serverBindings(ProtocolData data) {
        List<Binding> bindings = new ArrayList<>();
        addBinding(bindings, data.serverboundId("window_click"), GuiPackets.ServerboundWindowClick.class, GuiPackets.ServerboundWindowClick::new);
        addBinding(bindings, data.serverboundId("close_window"), GuiPackets.ServerboundCloseWindow.class, GuiPackets.ServerboundCloseWindow::new);
        return bindings;
    }

    private static void addBinding(List<Binding> bindings, int id, Class<? extends MinecraftPacket> type,
                                   Supplier<? extends MinecraftPacket> supplier) {
        if (id >= 0) {
            bindings.add(new Binding(id, type, supplier));
        }
    }

    @SuppressWarnings("unchecked")
    private static IntObjectMap<Supplier<? extends MinecraftPacket>> idMap(Object registry) throws ReflectiveOperationException {
        return (IntObjectMap<Supplier<? extends MinecraftPacket>>) ID_SUPPLIER_FIELD.get(registry);
    }

    @SuppressWarnings("unchecked")
    private static Object2IntMap<Class<? extends MinecraftPacket>> classMap(Object registry) throws ReflectiveOperationException {
        return (Object2IntMap<Class<? extends MinecraftPacket>>) CLASS_ID_FIELD.get(registry);
    }

    private static boolean allInstalled(Object registry, List<Binding> bindings) throws ReflectiveOperationException {
        IntObjectMap<Supplier<? extends MinecraftPacket>> ids = idMap(registry);
        Object2IntMap<Class<? extends MinecraftPacket>> classes = classMap(registry);
        for (Binding binding : bindings) {
            if (!ids.containsKey(binding.id()) || !classes.containsKey(binding.type())) {
                return false;
            }
        }
        return true;
    }

    private static boolean canInstall(Object registry, List<Binding> bindings) throws ReflectiveOperationException {
        IntObjectMap<Supplier<? extends MinecraftPacket>> ids = idMap(registry);
        Object2IntMap<Class<? extends MinecraftPacket>> classes = classMap(registry);
        for (Binding binding : bindings) {
            if (ids.containsKey(binding.id()) || classes.containsKey(binding.type())) {
                return false;
            }
        }
        return true;
    }

    private static void apply(Object registry, List<Binding> bindings) throws ReflectiveOperationException {
        IntObjectMap<Supplier<? extends MinecraftPacket>> ids = idMap(registry);
        Object2IntMap<Class<? extends MinecraftPacket>> classes = classMap(registry);
        for (Binding binding : bindings) {
            ids.put(binding.id(), binding.supplier());
            classes.put(binding.type(), binding.id());
        }
    }

    private record Binding(int id, Class<? extends MinecraftPacket> type, Supplier<? extends MinecraftPacket> supplier) {
    }
}
