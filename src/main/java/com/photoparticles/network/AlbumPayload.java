package com.photoparticles.network;

import com.photoparticles.PhotoParticlesMod;
import com.photoparticles.block.MediaStyle;
import com.photoparticles.block.PhotoBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 一次上传整个相册：多帧画面 + 轮播间隔 + 显示样式。 */
public record AlbumPayload(BlockPos pos, int intervalTicks, List<PhotoBlockEntity.Frame> frames, MediaStyle style)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<AlbumPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(PhotoParticlesMod.MOD_ID, "upload_album"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AlbumPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos);
                buf.writeVarInt(payload.intervalTicks);
                buf.writeVarInt(payload.frames.size());
                for (PhotoBlockEntity.Frame frame : payload.frames) {
                    buf.writeVarInt(frame.width());
                    buf.writeVarInt(frame.height());
                    buf.writeVarIntArray(frame.pixels());
                }
                StylePayload.writeStyle(buf, payload.style);
            },
            buf -> {
                BlockPos pos = buf.readBlockPos();
                int interval = buf.readVarInt();
                int count = buf.readVarInt();
                if (count < 0 || count > PhotoBlockEntity.MAX_FRAMES) {
                    throw new io.netty.handler.codec.DecoderException("album frame count out of range: " + count);
                }
                List<PhotoBlockEntity.Frame> frames = new ArrayList<>(Math.min(count, PhotoBlockEntity.MAX_FRAMES));
                for (int i = 0; i < count; i++) {
                    int width = buf.readVarInt();
                    int height = buf.readVarInt();
                    int[] pixels = buf.readVarIntArray();
                    frames.add(new PhotoBlockEntity.Frame(width, height, pixels));
                }
                MediaStyle style = StylePayload.readStyle(buf);
                return new AlbumPayload(pos, interval, frames, style);
            }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
