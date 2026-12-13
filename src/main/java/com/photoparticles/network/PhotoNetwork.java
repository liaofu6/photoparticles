package com.photoparticles.network;

import com.photoparticles.block.PhotoBlockEntity;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class PhotoNetwork {
    private static final int MAX_PAYLOAD_BYTES = 1 << 21;
    private static final int MAX_ALBUM_BYTES = 8 << 20;
    private static final int MAX_VIDEO_BYTES = 12 << 20;
    private static final double MAX_DISTANCE_SQR = 64.0D;
    /** 视频方块可能离玩家很远，索要数据时放宽到 128 格。 */
    private static final double MAX_REQUEST_DISTANCE_SQR = 128.0D * 128.0D;

    private PhotoNetwork() {
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay()
                .registerLarge(UploadPhotoPayload.TYPE, UploadPhotoPayload.CODEC, MAX_PAYLOAD_BYTES);
        PayloadTypeRegistry.serverboundPlay()
                .registerLarge(AlbumPayload.TYPE, AlbumPayload.CODEC, MAX_ALBUM_BYTES);
        PayloadTypeRegistry.serverboundPlay()
                .registerLarge(WebUploadPayload.TYPE, WebUploadPayload.CODEC, MAX_ALBUM_BYTES);
        PayloadTypeRegistry.serverboundPlay()
                .registerLarge(VideoSourcePayload.TYPE, VideoSourcePayload.CODEC, MAX_VIDEO_BYTES);
        PayloadTypeRegistry.serverboundPlay()
                .register(VideoRequestPayload.TYPE, VideoRequestPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay()
                .register(WebImageRequestPayload.TYPE, WebImageRequestPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .registerLarge(WebImageDataPayload.TYPE, WebImageDataPayload.CODEC, MAX_ALBUM_BYTES);
        PayloadTypeRegistry.serverboundPlay()
                .register(StylePayload.TYPE, StylePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay()
                .register(VideoControlPayload.TYPE, VideoControlPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .registerLarge(VideoDataPayload.TYPE, VideoDataPayload.CODEC, MAX_VIDEO_BYTES);

        ServerPlayNetworking.registerGlobalReceiver(UploadPhotoPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleUpload(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(VideoSourcePayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleVideoSource(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(AlbumPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleAlbum(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(WebUploadPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleWebUpload(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(VideoRequestPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleVideoRequest(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(WebImageRequestPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleWebImageRequest(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(StylePayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleStyle(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(VideoControlPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            context.server().execute(() -> handleVideoControl(player, payload));
        });
    }

    private static void handleVideoControl(ServerPlayer player, VideoControlPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof com.photoparticles.block.VideoBlockEntity video) {
            video.applyControl(payload.speedPercent(), payload.looping(), payload.paused(), payload.restart());
        }
    }

    private static void handleStyle(ServerPlayer player, StylePayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof PhotoBlockEntity photo) {
            photo.setStyle(payload.style());
        } else if (blockEntity instanceof com.photoparticles.block.VideoBlockEntity video) {
            video.setStyle(payload.style());
        }
    }

    private static void handleWebImageRequest(ServerPlayer player, WebImageRequestPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_REQUEST_DISTANCE_SQR) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof com.photoparticles.block.WebBlockEntity web && web.hasImage()) {
            ServerPlayNetworking.send(player, new WebImageDataPayload(payload.pos(), web.getImageVersion(),
                    web.getWidth(), web.getHeight(), web.getPixels()));
        }
    }

    private static void handleVideoRequest(ServerPlayer player, VideoRequestPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_REQUEST_DISTANCE_SQR) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof com.photoparticles.block.VideoBlockEntity video && video.hasData()) {
            ServerPlayNetworking.send(player,
                    new VideoDataPayload(payload.pos(), video.getDataVersion(), video.getData(), video.getAudio()));
        }
    }

    private static void handleVideoSource(ServerPlayer player, VideoSourcePayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof com.photoparticles.block.VideoBlockEntity video) {
            byte[] data = payload.data();
            if (data == null || data.length > VideoSourcePayload.MAX_DATA) {
                return;
            }
            byte[] audio = payload.audio();
            if (audio != null && audio.length > VideoSourcePayload.MAX_AUDIO) {
                return;
            }
            Direction facing = Direction.fromYRot(player.getYRot()).getOpposite();
            video.setSource(payload.path(), facing, data, audio);
        }
    }

    private static void handleUpload(ServerPlayer player, UploadPhotoPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        int width = payload.width();
        int height = payload.height();
        int[] pixels = payload.pixels();
        if (width <= 0 || height <= 0 || width > PhotoBlockEntity.MAX_SIDE || height > PhotoBlockEntity.MAX_SIDE
                || pixels == null || pixels.length != width * height) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof PhotoBlockEntity photo) {
            // 照片朝向玩家：平面法线取玩家视线反方向
            Direction facing = Direction.fromYRot(player.getYRot()).getOpposite();
            photo.setImage(width, height, pixels, facing, payload.style());
        }
    }

    private static void handleWebUpload(ServerPlayer player, WebUploadPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        String url = payload.url() == null ? "" : payload.url().trim();
        String lower = url.toLowerCase(java.util.Locale.ROOT);
        boolean allowed = url.isEmpty() || lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("file://") || lower.startsWith("about:");
        if (!allowed || url.length() > com.photoparticles.block.WebBlockEntity.MAX_URL) {
            return;
        }
        int width = payload.width();
        int height = payload.height();
        int[] pixels = payload.pixels();
        if (width <= 0 || height <= 0 || width > 1024 || height > 1024
                || pixels == null || pixels.length != width * height
                || (long) width * height > 1024L * 1024L) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof com.photoparticles.block.WebBlockEntity web) {
            Direction facing = Direction.fromYRot(player.getYRot()).getOpposite();
            web.setWebContent(url, payload.scrollPermille(), payload.refreshSeconds(), payload.renderWidth(),
                    width, height, pixels, facing, payload.style());
        }
    }

    private static void handleAlbum(ServerPlayer player, AlbumPayload payload) {
        if (player.distanceToSqr(
                payload.pos().getX() + 0.5D,
                payload.pos().getY() + 0.5D,
                payload.pos().getZ() + 0.5D) > MAX_DISTANCE_SQR) {
            return;
        }
        if (payload.frames() == null || payload.frames().isEmpty()
                || payload.frames().size() > PhotoBlockEntity.MAX_FRAMES) {
            return;
        }
        long totalPixels = 0L;
        for (PhotoBlockEntity.Frame frame : payload.frames()) {
            if (frame == null || !frame.isValid()) {
                return;
            }
            totalPixels += (long) frame.width() * frame.height();
        }
        if (totalPixels > 4L * PhotoBlockEntity.MAX_SIDE * PhotoBlockEntity.MAX_SIDE) {
            return;
        }
        BlockEntity blockEntity = player.level().getBlockEntity(payload.pos());
        if (blockEntity instanceof PhotoBlockEntity photo) {
            Direction facing = Direction.fromYRot(player.getYRot()).getOpposite();
            photo.setAlbum(payload.frames(), payload.intervalTicks(), facing, payload.style());
        }
    }
}
