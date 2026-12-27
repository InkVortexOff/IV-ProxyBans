package ru.inkvortex.proxybans.gui;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.connection.MinecraftSessionHandler;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import com.velocitypowered.proxy.protocol.packet.chat.ComponentHolder;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;

public final class GuiPackets {

    public static final int WINDOW_ID = 100;
    public static final int CHEST_6_ROWS_TYPE = 5;

    private GuiPackets() {
    }

    public static final class ClientboundOpenWindow implements MinecraftPacket {

        private int windowId = WINDOW_ID;
        private int inventoryType = CHEST_6_ROWS_TYPE;
        private Component title = Component.empty();
        private byte[] raw;

        public ClientboundOpenWindow() {
        }

        public ClientboundOpenWindow(int windowId, int inventoryType, Component title) {
            this.windowId = windowId;
            this.inventoryType = inventoryType;
            this.title = title == null ? Component.empty() : title;
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.readBytes(raw);
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            if (raw != null) {
                buf.writeBytes(raw);
                return;
            }
            ProtocolUtils.writeVarInt(buf, windowId);
            ProtocolUtils.writeVarInt(buf, inventoryType);
            new ComponentHolder(version, title).write(buf);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return false;
        }
    }

    public static final class ClientboundSetSlot implements MinecraftPacket {

        private int windowId = WINDOW_ID;
        private int stateId;
        private int slot;
        private SlotData item = SlotData.EMPTY;
        private byte[] raw;

        public ClientboundSetSlot() {
        }

        public ClientboundSetSlot(int windowId, int stateId, int slot, SlotData item) {
            this.windowId = windowId;
            this.stateId = stateId;
            this.slot = slot;
            this.item = item == null ? SlotData.EMPTY : item;
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.readBytes(raw);
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            if (raw != null) {
                buf.writeBytes(raw);
                return;
            }
            ProtocolUtils.writeVarInt(buf, windowId);
            ProtocolUtils.writeVarInt(buf, stateId);
            buf.writeShort(slot);
            SlotCodec.write(buf, version, item);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return false;
        }
    }

    public static final class ClientboundCloseWindow implements MinecraftPacket {

        private int windowId = WINDOW_ID;
        private byte[] raw;

        public ClientboundCloseWindow() {
        }

        public ClientboundCloseWindow(int windowId) {
            this.windowId = windowId;
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.readBytes(raw);
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            if (raw != null) {
                buf.writeBytes(raw);
                return;
            }
            ProtocolUtils.writeVarInt(buf, windowId);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return false;
        }
    }

    public static final class ClientboundSetCursorItem implements MinecraftPacket {

        private SlotData item = SlotData.EMPTY;
        private byte[] raw;

        public ClientboundSetCursorItem() {
        }

        public ClientboundSetCursorItem(SlotData item) {
            this.item = item == null ? SlotData.EMPTY : item;
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.readBytes(raw);
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            if (raw != null) {
                buf.writeBytes(raw);
                return;
            }
            SlotCodec.write(buf, version, item);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return false;
        }
    }

    public static final class ServerboundWindowClick implements MinecraftPacket {

        private byte[] raw = new byte[0];
        private int windowId = -1;
        private int slot;

        public ServerboundWindowClick() {
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), raw);
            ByteBuf copy = Unpooled.wrappedBuffer(raw);
            try {
                windowId = ProtocolUtils.readVarInt(copy);
                if (copy.isReadable()) {
                    ProtocolUtils.readVarInt(copy);
                }
                if (copy.readableBytes() >= 2) {
                    slot = copy.readShort();
                }
            } catch (RuntimeException e) {
                windowId = -1;
                slot = -1;
            }
            buf.readerIndex(buf.writerIndex());
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            buf.writeBytes(raw);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return ChestGuiService.handleWindowClick(handler, windowId, slot);
        }
    }

    public static final class ServerboundCloseWindow implements MinecraftPacket {

        private byte[] raw = new byte[0];
        private int windowId = -1;

        public ServerboundCloseWindow() {
        }

        @Override
        public void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            raw = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), raw);
            ByteBuf copy = Unpooled.wrappedBuffer(raw);
            try {
                windowId = copy.isReadable() ? ProtocolUtils.readVarInt(copy) : -1;
            } catch (RuntimeException e) {
                windowId = -1;
            }
            buf.readerIndex(buf.writerIndex());
        }

        @Override
        public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
            buf.writeBytes(raw);
        }

        @Override
        public boolean handle(MinecraftSessionHandler handler) {
            return ChestGuiService.handleWindowClose(handler, windowId);
        }
    }
}
