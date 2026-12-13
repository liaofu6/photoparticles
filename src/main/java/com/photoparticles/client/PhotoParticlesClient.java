package com.photoparticles.client;

import com.photoparticles.block.PhotoBlockEntities;
import com.photoparticles.client.render.PhotoBlockRenderer;
import com.photoparticles.client.render.VideoBlockRenderer;
import com.photoparticles.client.render.WebBlockRenderer;
import com.photoparticles.client.video.VideoJobs;
import com.photoparticles.client.video.VideoTranscoder;
import com.photoparticles.network.VideoDataPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PhotoParticlesClient implements ClientModInitializer {
    /** 图片解码放到后台线程，避免阻塞渲染线程造成卡顿。 */
    private static final ExecutorService DECODER = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "photoparticles-decoder");
        thread.setDaemon(true);
        return thread;
    });

    public static void runAsync(Runnable task) {
        DECODER.execute(task);
    }

    public static void notifyPlayer(String text) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.sendOverlayMessage(Component.literal(text));
        }
    }

    @Override
    public void onInitializeClient() {
        BlockEntityRenderers.register(PhotoBlockEntities.PHOTO_BLOCK_ENTITY, context -> new PhotoBlockRenderer());
        BlockEntityRenderers.register(PhotoBlockEntities.VIDEO_BLOCK_ENTITY, context -> new VideoBlockRenderer());
        BlockEntityRenderers.register(PhotoBlockEntities.WEB_BLOCK_ENTITY, context -> new WebBlockRenderer());
        registerWebImageReceiver();

        ClientPlayNetworking.registerGlobalReceiver(VideoDataPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    VideoDataCache.put(payload.pos(), payload.version(), payload.data(), payload.audio());
                    com.photoparticles.client.audio.VideoAudioPlayer.track(payload.pos());
                    notifyPlayer("收到视频数据 " + String.format("%.2f", payload.data().length / 1048576.0D) + " MB");
                }));

        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> {
                    for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                        if (blockEntity instanceof com.photoparticles.block.VideoBlockEntity video
                                && video.getSource() != null && !video.getSource().isEmpty()) {
                            com.photoparticles.client.audio.VideoAudioPlayer.track(blockEntity.getBlockPos());
                        } else if (blockEntity instanceof com.photoparticles.block.WebBlockEntity web
                                && !web.getUrl().isEmpty()) {
                            com.photoparticles.client.web.WebAutoRefresh.track(blockEntity.getBlockPos());
                        }
                    }
                });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD.register(
                (world, chunk) -> {
                    com.photoparticles.client.audio.VideoAudioPlayer.untrackChunk(chunk);
                    com.photoparticles.client.web.WebAutoRefresh.untrackChunk(chunk);
                    for (BlockPos pos : chunk.getBlockEntities().keySet()) {
                        PhotoBlockRenderer.release(pos);
                        VideoBlockRenderer.release(pos);
                        com.photoparticles.client.render.WebBlockRenderer.release(pos);
                    }
                });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            VideoJobs.tick();
            com.photoparticles.client.audio.VideoAudioPlayer.tick();
            com.photoparticles.client.web.WebAutoRefresh.tick();
        });
    }

    /** 网页截图按需下发，收到后进客户端缓存，渲染器下一次绘制就能用上。 */
    private static void registerWebImageReceiver() {
        ClientPlayNetworking.registerGlobalReceiver(
                com.photoparticles.network.WebImageDataPayload.TYPE, (payload, context) ->
                        context.client().execute(() -> WebImageCache.put(payload.pos(), payload.version(),
                                payload.width(), payload.height(), payload.pixels())));
    }

    public static void openWebScreen(BlockPos pos) {
        if (!ensureSupported()) {
            return;
        }
        Minecraft.getInstance().setScreenAndShow(new WebBlockScreen(pos));
    }

    public static void openUploadScreen(BlockPos pos) {
        if (!ensureSupported()) {
            return;
        }
        Minecraft.getInstance().setScreenAndShow(new PhotoUploadScreen(pos, false));
    }

    public static void openVideoScreen(BlockPos pos) {
        if (!ensureSupported()) {
            return;
        }
        Minecraft.getInstance().setScreenAndShow(new PhotoUploadScreen(pos, true));
    }

    /** 潜行右键：快速暂停/继续视频。 */
    public static void toggleVideoPause(BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) {
            return;
        }
        if (minecraft.level.getBlockEntity(pos) instanceof com.photoparticles.block.VideoBlockEntity video) {
            ClientPlayNetworking.send(new com.photoparticles.network.VideoControlPayload(
                    pos, video.getSpeedPercent(), video.isLooping(), !video.isPaused(), false));
        }
    }

    private static boolean ensureSupported() {
        if (PhotoBlockRenderer.imageSupportAvailable()) {
            return true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.sendOverlayMessage(
                    Component.literal("当前运行环境缺少图片解码能力，方块只能显示模型"));
        }
        return false;
    }
}
