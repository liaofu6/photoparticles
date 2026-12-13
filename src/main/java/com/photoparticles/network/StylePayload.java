package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import com.photoparticles.block.MediaStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 只修改方块显示样式，不重新上传图片，包体很小。 */
public record StylePayload(BlockPos pos, MediaStyle style) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StylePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "style"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StylePayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                writeStyle(buf, payload.style);
            },
            buf -> new StylePayload(buf.readBlockPos(), readStyle(buf))
    );

    static void writeStyle(RegistryFriendlyByteBuf buf, MediaStyle style) {
        MediaStyle value = style == null ? MediaStyle.DEFAULT : style;
        buf.writeVarInt(value.brightness());
        buf.writeVarInt(value.opacity());
        buf.writeVarInt(value.scale());
        buf.writeVarInt(value.offsetX());
        buf.writeVarInt(value.offsetY());
    }

    static MediaStyle readStyle(RegistryFriendlyByteBuf buf) {
        return new MediaStyle(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
