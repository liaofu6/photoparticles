package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 视频播放控制：速度、循环、暂停、从头播放。 */
public record VideoControlPayload(BlockPos pos, int speedPercent, boolean looping, boolean paused, boolean restart)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<VideoControlPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "video_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VideoControlPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeVarInt(payload.speedPercent);
                buf.writeBoolean(payload.looping);
                buf.writeBoolean(payload.paused);
                buf.writeBoolean(payload.restart);
            },
            buf -> new VideoControlPayload(buf.readBlockPos(), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean())
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
