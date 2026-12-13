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
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        url = input.getStringOr("Url", "");
        scrollPermille = Math.max(0, Math.min(1000, input.getIntOr("ScrollPermille", 0)));
        refreshSeconds = Math.max(0, Math.min(3600, input.getIntOr("RefreshSeconds", 0)));
        renderWidth = clampWidth(input.getIntOr("RenderWidth", 512));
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
        super.setImage(width, height, pixels, newFacing, newStyle);
    }

    private static int clampWidth(int width) {
        return Math.max(192, Math.min(1024, width));
    }
}
