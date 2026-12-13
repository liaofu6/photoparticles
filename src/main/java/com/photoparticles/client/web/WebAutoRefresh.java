package com.photoparticles.client.web;

import com.photoparticles.block.WebBlockEntity;
import com.photoparticles.network.WebUploadPayload;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 网页方块的自动刷新：附近有浏览器的客户端按方块设定的间隔重新截图并上传。
 */
public final class WebAutoRefresh {
    private static final int MAX_DISTANCE = 32;
    private static final int CHECK_INTERVAL_TICKS = 20;

    private static final Map<BlockPos, Long> LAST_CAPTURE = new ConcurrentHashMap<>();
    private static final Set<BlockPos> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static int ticks;

    private WebAutoRefresh() {
    }

    public static void track(BlockPos pos) {
        LAST_CAPTURE.putIfAbsent(pos, 0L);
    }

    public static void untrackChunk(LevelChunk chunk) {
        for (BlockPos pos : chunk.getBlockEntities().keySet()) {
            LAST_CAPTURE.remove(pos);
            IN_FLIGHT.remove(pos);
        }
    }

    public static void clearAll() {
        LAST_CAPTURE.clear();
        IN_FLIGHT.clear();
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            clearAll();
            WebCapture.closeIfIdle(30000L);
            return;
        }
        WebCapture.closeIfIdle(60000L);
        if (++ticks % CHECK_INTERVAL_TICKS != 0 || LAST_CAPTURE.isEmpty()) {
            return;
        }
        if (!WebCapture.supported()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<BlockPos, Long> entry : LAST_CAPTURE.entrySet()) {
            BlockPos pos = entry.getKey();
            if (IN_FLIGHT.contains(pos)) {
                continue;
            }
            BlockEntity blockEntity = minecraft.level.getBlockEntity(pos);
            if (!(blockEntity instanceof WebBlockEntity web)
                    || web.getUrl().isEmpty() || web.getRefreshSeconds() <= 0) {
                continue;
            }
            if (minecraft.player.distanceToSqr(
                    pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                    > (double) MAX_DISTANCE * MAX_DISTANCE) {
                continue;
            }
            if (now - entry.getValue() < web.getRefreshSeconds() * 1000L) {
                continue;
            }
            IN_FLIGHT.add(pos);
            LAST_CAPTURE.put(pos, now);
            int width = web.getRenderWidth();
            int height = Math.max(144, (int) Math.round(width * 0.75D));
            String url = web.getUrl();
            int scroll = web.getScrollPermille();
            int refresh = web.getRefreshSeconds();
            WebCapture.capture(url, width, height, scroll / 1000.0D).whenComplete((result, error) -> {
                IN_FLIGHT.remove(pos);
                if (error != null || result == null) {
                    return;
                }
                Minecraft.getInstance().execute(() -> {
                    if (Minecraft.getInstance().getConnection() == null || Minecraft.getInstance().level == null) {
                        return;
                    }
                    BlockEntity current = Minecraft.getInstance().level.getBlockEntity(pos);
                    if (current instanceof WebBlockEntity latest) {
                        ClientPlayNetworking.send(new WebUploadPayload(pos, latest.getUrl(), scroll, refresh,
                                width, result.width(), result.height(), result.pixels(), latest.getStyle()));
                    }
                });
            });
        }
    }
}
