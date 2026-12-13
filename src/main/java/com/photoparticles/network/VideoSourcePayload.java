package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record VideoSourcePayload(BlockPos pos, String path, byte[] data, byte[] audio) implements CustomPacketPayload {
    /** 视频数据体积上限。数据只在需要时单独下发，所以可以放宽到 8 MB。 */
    public static final int MAX_DATA = 8 * 1024 * 1024;
    /** 音轨体积上限。 */
    public static final int MAX_AUDIO = 2 * 1024 * 1024;

    public static final CustomPacketPayload.Type<VideoSourcePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "video_source"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VideoSourcePayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeUtf(payload.path, 512);
                buf.writeByteArray(payload.data);
                buf.writeByteArray(payload.audio == null ? new byte[0] : payload.audio);
            },
            buf -> new VideoSourcePayload(buf.readBlockPos(), buf.readUtf(512),
                    buf.readByteArray(MAX_DATA), buf.readByteArray(MAX_AUDIO))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
