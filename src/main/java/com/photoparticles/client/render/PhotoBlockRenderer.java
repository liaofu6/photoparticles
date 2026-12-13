package com.photoparticles.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.photoparticles.PhotoParticlesMod;
import com.photoparticles.block.PhotoBlockEntity;
import com.photoparticles.block.MediaStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.LightCoordsUtil;

/**
 * 用一张动态纹理四边形渲染照片，纹理与像素一一对应，边缘不会被粒子柔化。
 */
public class PhotoBlockRenderer implements BlockEntityRenderer<PhotoBlockEntity, PhotoBlockRenderer.State> {
    public static final float PIXEL_SIZE = 1.0F / 144.0F;

    private static Boolean imageSupport;

    /**
     * 部分运行环境（例如安卓启动器）缺少 java.desktop，ImageIO 不可用。
     * 这时只保留方块模型，不绘制照片平面，避免渲染线程抛错。
     */
    public static boolean imageSupportAvailable() {
        if (imageSupport == null) {
            try {
                Class.forName("javax.imageio.ImageIO");
                Class.forName("java.awt.image.BufferedImage");
                imageSupport = Boolean.TRUE;
            } catch (Throwable t) {
                imageSupport = Boolean.FALSE;
                PhotoParticlesMod.LOGGER.warn("Image decoding is unavailable in this runtime, photo blocks will render as plain blocks");
            }
        }
        return imageSupport;
    }

    private static final Map<BlockPos, java.util.List<TextureEntry>> TEXTURES = new HashMap<>();

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(PhotoBlockEntity blockEntity, State state, float partialTick,
                                   Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay overlay) {
        BlockEntityRenderState.extractBase(blockEntity, state, overlay);
        state.pos = blockEntity.getBlockPos();
        state.frames.clear();
        for (int i = 0; i < blockEntity.getFrameCount(); i++) {
            PhotoBlockEntity.Frame frame = blockEntity.getFrame(i);
            if (frame != null && frame.isValid()) {
                state.frames.add(frame);
            }
        }
        state.intervalTicks = Math.max(1, blockEntity.getIntervalTicks());
        state.facing = blockEntity.getFacing();
        state.style = blockEntity.getStyle();
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState cameraState) {
        if (state.frames.isEmpty()) {
            return;
        }
        if (!imageSupportAvailable()) {
            return;
        }
        pruneTextures(state.pos, state.frames.size());
        int index = 0;
        if (state.frames.size() > 1 && Minecraft.getInstance().level != null) {
            long ticks = Minecraft.getInstance().level.getGameTime();
            index = (int) ((ticks / state.intervalTicks) % state.frames.size());
        }
        PhotoBlockEntity.Frame frame = state.frames.get(index);
        Identifier texture = textureFor(state.pos, index, frame);

        Direction normal = state.facing;
        double rightX = normal.getStepZ();
        double rightZ = -normal.getStepX();
        double scale = state.style.scaleFactor();
        double planeWidth = frame.width() * PIXEL_SIZE * scale;
        double planeHeight = frame.height() * PIXEL_SIZE * scale;
        double centerX = 0.5D + normal.getStepX() * 0.55D + rightX * state.style.offsetBlocksX();
        double centerZ = 0.5D + normal.getStepZ() * 0.55D + rightZ * state.style.offsetBlocksX();
        double bottomY = 1.02D + state.style.offsetBlocksY();
        double x0 = centerX - rightX * planeWidth / 2.0D;
        double z0 = centerZ - rightZ * planeWidth / 2.0D;
        double x1 = centerX + rightX * planeWidth / 2.0D;
        double z1 = centerZ + rightZ * planeWidth / 2.0D;
        double y1 = bottomY + planeHeight;
        float nx = normal.getStepX();
        float nz = normal.getStepZ();
        int light = LightCoordsUtil.FULL_BRIGHT;
        int color = state.style.vertexColor();

        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucentEmissive(texture), (pose, buffer) -> {
            buffer.addVertex(pose, (float) x0, (float) bottomY, (float) z0)
                    .setColor(color).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, 0.0F, nz);
            buffer.addVertex(pose, (float) x1, (float) bottomY, (float) z1)
                    .setColor(color).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, 0.0F, nz);
            buffer.addVertex(pose, (float) x1, (float) y1, (float) z1)
                    .setColor(color).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, 0.0F, nz);
            buffer.addVertex(pose, (float) x0, (float) y1, (float) z0)
                    .setColor(color).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, 0.0F, nz);
        });
    }

    private static Identifier textureFor(BlockPos pos, int index, PhotoBlockEntity.Frame frame) {
        java.util.List<TextureEntry> list = TEXTURES.computeIfAbsent(pos, key -> new ArrayList<>());
        while (list.size() <= index) {
            list.add(null);
        }
        TextureEntry entry = list.get(index);
        if (entry != null && entry.pixels == frame.pixels()
                && entry.width == frame.width() && entry.height == frame.height()) {
            return entry.id;
        }
        Identifier id = entry != null ? entry.id : Identifier.fromNamespaceAndPath("photoparticles",
                "dyn/photo_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ() + "_" + index);
        int width = frame.width();
        int height = frame.height();
        int[] pixels = frame.pixels();
        NativeImage image = new NativeImage(width, height, true);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setPixelABGR(x, y, toAbgr(pixels[y * width + x]));
            }
        }
        DynamicTexture texture = new DynamicTexture(() -> "photoparticles photo", image);
        if (entry != null) {
            entry.texture.close();
        }
        Minecraft.getInstance().getTextureManager().register(id, texture);
        list.set(index, new TextureEntry(id, texture, pixels, width, height));
        return id;
    }

    /** 方块换成更少的帧时，把多出来的纹理关掉。 */
    private static void pruneTextures(BlockPos pos, int frameCount) {
        java.util.List<TextureEntry> list = TEXTURES.get(pos);
        if (list == null || list.size() <= frameCount) {
            return;
        }
        for (int i = list.size() - 1; i >= frameCount; i--) {
            TextureEntry entry = list.remove(i);
            if (entry != null) {
                entry.texture.close();
            }
        }
    }

    public static int toAbgr(int argb) {
        return ((argb >>> 24) & 0xFF) << 24
                | (argb & 0xFF) << 16
                | ((argb >>> 8) & 0xFF) << 8
                | ((argb >>> 16) & 0xFF);
    }

    /** 区块卸载时释放纹理，避免长时间游戏后显存被旧图占满。 */
    public static void release(BlockPos pos) {
        java.util.List<TextureEntry> list = TEXTURES.remove(pos);
        if (list == null) {
            return;
        }
        for (TextureEntry entry : list) {
            if (entry != null) {
                entry.texture.close();
            }
        }
    }

    private record TextureEntry(Identifier id, DynamicTexture texture, int[] pixels, int width, int height) {
    }

    public static class State extends BlockEntityRenderState {
        public BlockPos pos = BlockPos.ZERO;
        public final java.util.List<PhotoBlockEntity.Frame> frames = new ArrayList<>();
        public int intervalTicks = 60;
        public Direction facing = Direction.SOUTH;
        public MediaStyle style = MediaStyle.DEFAULT;
    }
}
