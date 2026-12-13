package com.photoparticles.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.photoparticles.block.MediaStyle;
import com.photoparticles.block.WebBlockEntity;
import com.photoparticles.client.WebImageCache;
import com.photoparticles.client.web.WebAutoRefresh;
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
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;

/**
 * 网页方块渲染：截图按需向服务端请求，只有收到数据后才建纹理。
 * 大图不进区块包，避免走路加载区块时被几十万个像素拖慢。
 */
public class WebBlockRenderer implements BlockEntityRenderer<WebBlockEntity, WebBlockRenderer.State> {
    private static final Map<BlockPos, TextureEntry> TEXTURES = new HashMap<>();

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(WebBlockEntity blockEntity, State state, float partialTick,
                                   Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay overlay) {
        BlockEntityRenderState.extractBase(blockEntity, state, overlay);
        state.pos = blockEntity.getBlockPos();
        state.facing = blockEntity.getFacing();
        state.style = blockEntity.getStyle();
        state.version = blockEntity.getImageVersion();
        state.width = blockEntity.getImageWidth();
        state.height = blockEntity.getImageHeight();
        if (!blockEntity.getUrl().isEmpty()) {
            WebAutoRefresh.track(state.pos);
        }
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState cameraState) {
        if (state.width <= 0 || state.height <= 0 || !PhotoBlockRenderer.imageSupportAvailable()) {
            return;
        }
        WebImageCache.Entry entry = WebImageCache.get(state.pos);
        if (entry == null || entry.version() != state.version) {
            WebImageCache.request(state.pos);
            return;
        }
        if (entry.width() <= 0 || entry.height() <= 0) {
            return;
        }
        Identifier texture = textureFor(state.pos, entry);
        drawQuad(state, texture, entry.width(), entry.height(), poseStack, collector);
    }

    private static void drawQuad(State state, Identifier texture, int width, int height,
                                 PoseStack poseStack, SubmitNodeCollector collector) {
        Direction normal = state.facing;
        double rightX = normal.getStepZ();
        double rightZ = -normal.getStepX();
        double scale = state.style.scaleFactor();
        double planeWidth = width * PhotoBlockRenderer.PIXEL_SIZE * scale;
        double planeHeight = height * PhotoBlockRenderer.PIXEL_SIZE * scale;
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

    private static Identifier textureFor(BlockPos pos, WebImageCache.Entry entry) {
        TextureEntry cached = TEXTURES.get(pos);
        if (cached != null && cached.pixels == entry.pixels()) {
            return cached.id;
        }
        Identifier id = cached != null ? cached.id : Identifier.fromNamespaceAndPath("photoparticles",
                "dyn/web_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ());
        int width = entry.width();
        int height = entry.height();
        NativeImage image = new NativeImage(width, height, true);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setPixelABGR(x, y, PhotoBlockRenderer.toAbgr(entry.pixels()[y * width + x]));
            }
        }
        DynamicTexture texture = new DynamicTexture(() -> "photoparticles web", image);
        if (cached != null) {
            cached.texture.close();
        }
        Minecraft.getInstance().getTextureManager().register(id, texture);
        TEXTURES.put(pos, new TextureEntry(id, texture, entry.pixels()));
        return id;
    }

    /** 区块卸载时释放纹理，避免长时间游戏后显存被旧截图占满。 */
    public static void release(BlockPos pos) {
        TextureEntry entry = TEXTURES.remove(pos);
        if (entry != null) {
            entry.texture.close();
        }
        WebImageCache.clear(pos);
    }

    private record TextureEntry(Identifier id, DynamicTexture texture, int[] pixels) {
    }

    public static class State extends BlockEntityRenderState {
        public BlockPos pos = BlockPos.ZERO;
        public Direction facing = Direction.SOUTH;
        public MediaStyle style = MediaStyle.DEFAULT;
        public int version;
        public int width;
        public int height;
    }
}
