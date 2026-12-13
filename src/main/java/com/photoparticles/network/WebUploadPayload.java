package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import com.photoparticles.block.MediaStyle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 网页截图 + 网址和渲染参数，一次上传到方块。 */
public record WebUploadPayload(BlockPos pos, String url, int scrollPermille, int refreshSeconds, int renderWidth,
                              int width, int height, int[] pixels, MediaStyle style)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<WebUploadPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "upload_web"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WebUploadPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeUtf(payload.url == null ? "" : payload.url, 512);
                buf.writeVarInt(payload.scrollPermille);
                buf.writeVarInt(payload.refreshSeconds);
                buf.writeVarInt(payload.renderWidth);
                buf.writeVarInt(payload.width);
                buf.writeVarInt(payload.height);
                buf.writeVarIntArray(payload.pixels);
                StylePayload.writeStyle(buf, payload.style);
            },
            buf -> new WebUploadPayload(buf.readBlockPos(), buf.readUtf(512), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarIntArray(), StylePayload.readStyle(buf))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
