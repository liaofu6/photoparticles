package com.photoparticles.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 网页方块：在照片方块的画面存储之上，多存网址、滚动位置、刷新间隔和渲染宽度。
 */
public class WebBlockEntity extends PhotoBlockEntity {
    public static final int MAX_URL = 512;

    private String url = "";
    /** 0 表示只显示页面顶部，1000 表示滚到底。 */
    private int scrollPermille;
    /** 0 表示只手动刷新。 */
    private int refreshSeconds;
    private int renderWidth = 512;
    /** 画面版本号，客户端据此判断缓存是否过期。 */
    private int imageVersion;
    /** 画面尺寸单独存一份：像素数据不走同步包，客户端仍要知道画面多大。 */
    private int imageWidth;
    private int imageHeight;

    public WebBlockEntity(BlockPos pos, BlockState state) {
        super(PhotoBlockEntities.WEB_BLOCK_ENTITY, pos, state);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("Url", url);
        output.putInt("ScrollPermille", scrollPermille);
        output.putInt("RefreshSeconds", refreshSeconds);
        output.putInt("RenderWidth", renderWidth);
        output.putInt("ImageVersion", imageVersion);
        output.putInt("ImageWidth", imageWidth);
        output.putInt("ImageHeight", imageHeight);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        url = input.getStringOr("Url", "");
        scrollPermille = Math.max(0, Math.min(1000, input.getIntOr("ScrollPermille", 0)));
        refreshSeconds = Math.max(0, Math.min(3600, input.getIntOr("RefreshSeconds", 0)));
        renderWidth = clampWidth(input.getIntOr("RenderWidth", 512));
        imageVersion = input.getIntOr("ImageVersion", 0);
        imageWidth = input.getIntOr("ImageWidth", 0);
        imageHeight = input.getIntOr("ImageHeight", 0);
    }

    /**
     * 同步包只带元信息。截图动辄几十万个像素，跟着区块包和方块更新包走会明显拖慢游戏，
     * 客户端需要画面时再单独请求。
     */
    @Override
    public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
        net.minecraft.nbt.CompoundTag tag = super.getUpdateTag(registries);
        for (int i = 0; i < PhotoBlockEntity.MAX_FRAMES; i++) {
            tag.remove("FramePixels" + i);
        }
        return tag;
    }

    public int getImageVersion() {
        return imageVersion;
    }

    public int getImageWidth() {
        return imageWidth;
    }

    public int getImageHeight() {
        return imageHeight;
    }

    public String getUrl() {
        return url;
    }

    public int getScrollPermille() {
        return scrollPermille;
    }

    public int getRefreshSeconds() {
        return refreshSeconds;
    }

    public int getRenderWidth() {
        return renderWidth;
    }

    /** 服务器收到新画面时调用：网址、滚动、刷新参数和像素一起更新。 */
    public void setWebContent(String newUrl, int newScrollPermille, int newRefreshSeconds, int newRenderWidth,
                              int width, int height, int[] pixels, Direction newFacing, MediaStyle newStyle) {
        this.url = newUrl == null ? "" : (newUrl.length() > MAX_URL ? newUrl.substring(0, MAX_URL) : newUrl);
        this.scrollPermille = Math.max(0, Math.min(1000, newScrollPermille));
        this.refreshSeconds = Math.max(0, Math.min(3600, newRefreshSeconds));
        this.renderWidth = clampWidth(newRenderWidth);
        this.imageVersion = this.level != null && this.level.getRandom() != null
                ? this.level.getRandom().nextInt()
                : (int) System.nanoTime();
        this.imageWidth = width;
        this.imageHeight = height;
        super.setImage(width, height, pixels, newFacing, newStyle);
    }

    private static int clampWidth(int width) {
        return Math.max(192, Math.min(1024, width));
    }
}
