package ru.inkvortex.proxybans.gui;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import com.velocitypowered.proxy.protocol.packet.chat.ComponentHolder;
import io.netty.buffer.ByteBuf;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.ListBinaryTag;
import net.kyori.adventure.nbt.StringBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class SlotCodec {

    private SlotCodec() {
    }

    public static void write(ByteBuf buf, ProtocolVersion version, SlotData slot) {
        ProtocolData data = ProtocolData.forProtocol(version.getProtocol());
        if (data == null) {
            buf.writeByte(0);
            return;
        }
        boolean empty = slot == null || slot.empty();
        if (data.legacySlot()) {
            writeLegacy(buf, version, data, slot, empty);
            return;
        }
        if (empty) {
            writeCount(buf, data, 0);
            return;
        }
        int itemId = data.itemId(slot.icon());
        if (itemId < 0) {
            writeCount(buf, data, 0);
            return;
        }
        writeCount(buf, data, Math.max(1, Math.min(64, slot.amount())));
        ProtocolUtils.writeVarInt(buf, itemId);
        int customNameId = data.componentId("custom_name");
        int loreId = data.componentId("lore");
        int profileId = data.componentId("profile");
        boolean hasName = slot.display() != null && customNameId >= 0;
        boolean hasLore = !slot.lore().isEmpty() && loreId >= 0;
        boolean hasProfile = hasProfile(slot) && profileId >= 0;
        int components = (hasName ? 1 : 0) + (hasLore ? 1 : 0) + (hasProfile ? 1 : 0);
        ProtocolUtils.writeVarInt(buf, components);
        ProtocolUtils.writeVarInt(buf, 0);
        if (hasName) {
            ProtocolUtils.writeVarInt(buf, customNameId);
            new ComponentHolder(version, slot.display()).write(buf);
        }
        if (hasLore) {
            ProtocolUtils.writeVarInt(buf, loreId);
            ProtocolUtils.writeVarInt(buf, slot.lore().size());
            for (Component line : slot.lore()) {
                new ComponentHolder(version, line).write(buf);
            }
        }
        if (hasProfile) {
            ProtocolUtils.writeVarInt(buf, profileId);
            writeProfile(buf, version, slot);
        }
    }

    private static void writeCount(ByteBuf buf, ProtocolData data, int count) {
        if (data.byteCount()) {
            buf.writeByte(count);
        } else {
            ProtocolUtils.writeVarInt(buf, count);
        }
    }

    private static void writeLegacy(ByteBuf buf, ProtocolVersion version, ProtocolData data, SlotData slot, boolean empty) {
        if (empty) {
            buf.writeBoolean(false);
            return;
        }
        int itemId = data.itemId(slot.icon());
        if (itemId < 0) {
            buf.writeBoolean(false);
            return;
        }
        buf.writeBoolean(true);
        ProtocolUtils.writeVarInt(buf, itemId);
        buf.writeByte(Math.max(1, Math.min(64, slot.amount())));
        BinaryTag tag = legacyNbt(slot);
        if (tag == null) {
            buf.writeByte(0);
        } else {
            ProtocolUtils.writeBinaryTag(buf, version, tag);
        }
    }

    private static BinaryTag legacyNbt(SlotData slot) {
        boolean hasName = slot.display() != null;
        boolean hasLore = !slot.lore().isEmpty();
        if (!hasName && !hasLore) {
            return null;
        }
        CompoundBinaryTag.Builder display = CompoundBinaryTag.builder();
        if (hasName) {
            display.putString("Name", GsonComponentSerializer.gson().serialize(slot.display()));
        }
        if (hasLore) {
            List<BinaryTag> lines = new ArrayList<>();
            for (Component line : slot.lore()) {
                lines.add(StringBinaryTag.stringBinaryTag(GsonComponentSerializer.gson().serialize(line)));
            }
            display.put("Lore", ListBinaryTag.from(lines));
        }
        return CompoundBinaryTag.builder().put("display", display.build()).build();
    }

    private static boolean hasProfile(SlotData slot) {
        return (slot.headName() != null && !slot.headName().isBlank())
                || (slot.headUuid() != null && !slot.headUuid().isBlank());
    }

    private static void writeProfile(ByteBuf buf, ProtocolVersion version, SlotData slot) {
        String name = slot.headName();
        UUID uuid = parseUuid(slot.headUuid());
        if (version.getProtocol() >= 773) {
            ProtocolUtils.writeVarInt(buf, 0);
        }
        boolean hasName = name != null && !name.isBlank();
        buf.writeBoolean(hasName);
        if (hasName) {
            ProtocolUtils.writeString(buf, name);
        }
        buf.writeBoolean(uuid != null);
        if (uuid != null) {
            ProtocolUtils.writeUuid(buf, uuid);
        }
        ProtocolUtils.writeVarInt(buf, 0);
        if (version.getProtocol() >= 773) {
            buf.writeBoolean(false);
            buf.writeBoolean(false);
            buf.writeBoolean(false);
            buf.writeBoolean(false);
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
}
