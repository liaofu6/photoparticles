package com.photoparticles.client;

import com.photoparticles.network.WebImageRequestPayload;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;

/** 客户端保存按需收到的网页截图，避免把大图塞进区块同步包。 */
public final class WebImageCache {
    public record Entry(int version, int width, int height, int[] pixels) {
    }

    private static final Map<BlockPos, Entry> DATA = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Long> LAST_REQUEST = new ConcurrentHashMap<>();
    private static final long REQUEST_INTERVAL_MS = 1000L;

    private WebImageCache() {
    }

    public static Entry get(BlockPos pos) {
        return DATA.get(pos);
    }

    public static void put(BlockPos pos, int version, int width, int height, int[] pixels) {
        if (width <= 0 || height <= 0 || pixels == null || pixels.length != width * height) {
            return;
        }
        DATA.put(pos, new Entry(version, width, height, pixels));
    }

    public static void request(BlockPos pos) {
        long now = System.currentTimeMillis();
        Long last = LAST_REQUEST.get(pos);
        if (last != null && now - last < REQUEST_INTERVAL_MS) {
            return;
        }
        LAST_REQUEST.put(pos, now);
        ClientPlayNetworking.send(new WebImageRequestPayload(pos));
    }

    public static void clear(BlockPos pos) {
        DATA.remove(pos);
        LAST_REQUEST.remove(pos);
    }
}
