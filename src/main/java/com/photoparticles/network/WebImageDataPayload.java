package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 服务端按需下发网页方块的截图，不进区块包。 */
public record WebImageDataPayload(BlockPos pos, int version, int width, int height, int[] pixels)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WebImageDataPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "web_image_data"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WebImageDataPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeVarInt(payload.version);
                buf.writeVarInt(payload.width);
                buf.writeVarInt(payload.height);
                buf.writeVarIntArray(payload.pixels);
            },
            buf -> new WebImageDataPayload(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarIntArray())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
