package com.photoparticles.client;

import com.photoparticles.block.MediaStyle;
import com.photoparticles.block.PhotoBlockEntity;
import com.photoparticles.block.VideoBlockEntity;
import com.photoparticles.client.render.PhotoBlockRenderer;
import com.photoparticles.network.StylePayload;
import com.photoparticles.network.UploadPhotoPayload;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

public class PhotoUploadScreen extends Screen {
    private static final int MAX_SIDE = 384;
    private static final int MAX_PREVIEW = 220;
    private static final int ROW_HEIGHT = 12;
    private static final int MAX_ENTRIES = 200;
    private static final int SLIDER_HEIGHT = 16;
    private static final String[] IMAGE_EXTENSIONS = {".png", ".jpg", ".jpeg", ".bmp", ".gif"};
    private static final String[] VIDEO_EXTENSIONS = {".gif", ".mp4"};

    private final BlockPos pos;
    private final boolean video;
    private File currentDir;
    private final List<Row> rows = new ArrayList<>();
    private final List<StyleSlider> sliders = new ArrayList<>();
    private int scroll;
    private File selectedFile;
    private int imageWidth;
    private int imageHeight;
    private int[] pixels;
    private int[] sourcePixels;
    private int sourceWidth;
    private int sourceHeight;
    private boolean cropMode;
    private boolean pickMode;
    private boolean selecting;
    private final List<PhotoBlockEntity.Frame> album = new ArrayList<>();
    private boolean videoPaused;
    private boolean videoLooping = true;
    private Button pauseButton;
    private Button loopButton;
    private double selStartX;
    private double selStartY;
    private double selX0;
    private double selY0;
    private double selX1;
    private double selY1;
    private int previewWidth;
    private int previewHeight;
    private int[] previewPixels;
    private Component status = Component.literal("点击左侧文件选择图片");
    private Button sendButton;

    private int listX;
    private int listTop;
    private int listWidth;
    private int listHeight;
    private int previewX;
    private int previewY;
    private int previewSize;
    private int contentBottom;
    private int stylePanelTop;

    public PhotoUploadScreen(BlockPos pos, boolean video) {
        super(Component.literal(video ? "视频方块" : "照片方块"));
        this.pos = pos;
        this.video = video;
        if (video) {
            this.status = Component.literal("选择 GIF 作为循环播放的视频");
        }
    }

    @Override
    protected void init() {
        File home = new File(System.getProperty("user.home", "."));
        File pictures = new File(home, "Pictures");
        this.currentDir = (pictures.isDirectory() ? pictures : home).getAbsoluteFile();
        this.refresh();

        int margin = 20;
        this.listX = margin;
        this.listTop = 52;
        this.contentBottom = this.height - 80;
        int contentHeight = Math.max(80, this.contentBottom - this.listTop);
        this.listHeight = contentHeight;
        this.listWidth = Math.min(280, Math.max(160, (int) (this.width * 0.36D)));

        int columnX = this.listX + this.listWidth + margin;
        int columnWidth = Math.max(80, this.width - columnX - margin);

        int panelHeight = SLIDER_HEIGHT * 6 + 6;
        this.stylePanelTop = this.contentBottom - panelHeight;
        int previewBottom = this.stylePanelTop - 16;
        this.previewSize = Math.max(40, Math.min(MAX_PREVIEW,
                Math.min(columnWidth, previewBottom - this.listTop)));
        this.previewX = columnX + (columnWidth - this.previewSize) / 2;
        this.previewY = this.listTop + Math.max(0, (previewBottom - this.listTop - this.previewSize) / 2);

        MediaStyle style = this.currentStyle();
        int panelX = columnX;
        int panelWidth = Math.min(columnWidth, 300);
        this.sliders.clear();
        this.sliders.add(new StyleSlider(panelX, this.stylePanelTop, panelWidth, "亮度",
                MediaStyle.MIN_BRIGHTNESS, MediaStyle.MAX_BRIGHTNESS, style.brightness(), "%"));
        this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT, panelWidth, "不透明度",
                MediaStyle.MIN_OPACITY, MediaStyle.MAX_OPACITY, style.opacity(), "%"));
        this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT * 2, panelWidth, "缩放",
                MediaStyle.MIN_SCALE, MediaStyle.MAX_SCALE, style.scale(), "%"));
        this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT * 3, panelWidth, "水平偏移",
                MediaStyle.MIN_OFFSET, MediaStyle.MAX_OFFSET, style.offsetX(), ""));
        this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT * 4, panelWidth, "垂直偏移",
                MediaStyle.MIN_OFFSET, MediaStyle.MAX_OFFSET, style.offsetY(), ""));
        if (this.video) {
            VideoBlockEntity videoEntity = this.currentVideoEntity();
            this.videoPaused = videoEntity != null && videoEntity.isPaused();
            this.videoLooping = videoEntity == null || videoEntity.isLooping();
            int speed = videoEntity != null ? videoEntity.getSpeedPercent() : 100;
            this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT * 5, panelWidth, "播放速度",
                    25, 400, speed, "%"));
        } else {
            this.sliders.add(new StyleSlider(panelX, this.stylePanelTop + SLIDER_HEIGHT * 5, panelWidth, "切换间隔",
                    1, 20, Math.max(1, Math.round(this.currentIntervalTicks() / 20.0F)), "s"));
        }

        int buttonY = this.height - 34;
        int buttonWidth = 100;
        int gap = 8;
        int startX = this.width / 2 - (buttonWidth * 4 + gap * 3) / 2;

        this.addRenderableWidget(Button.builder(Component.literal("上级目录"), b -> this.goUp())
                .bounds(startX, buttonY, buttonWidth, 20)
                .build());

        this.sendButton = Button.builder(Component.literal("发送到方块"), b -> this.send())
                .bounds(startX + buttonWidth + gap, buttonY, buttonWidth, 20)
                .build();
        this.addRenderableWidget(this.sendButton);

        this.addRenderableWidget(Button.builder(Component.literal("应用样式"), b -> this.applyStyle())
                .bounds(startX + (buttonWidth + gap) * 2, buttonY, buttonWidth, 20)
                .build());

        this.addRenderableWidget(Button.builder(Component.literal("关闭"), b -> this.onClose())
                .bounds(startX + (buttonWidth + gap) * 3, buttonY, buttonWidth, 20)
                .build());

        if (!this.video) {
            this.addEditButtons();
        } else {
            this.addVideoControls();
        }
    }

    /** 编辑按钮单独一行，只有照片方块用得上。 */
    private void addEditButtons() {
        String[] labels = {"左转90°", "右转90°", "水平翻转", "垂直翻转", "裁剪", "吸管去色", "加入相册", "清空相册", "重置"};
        int editWidth = 68;
        int editGap = 4;
        int editY = this.height - 58;
        int x = this.width / 2 - (editWidth * labels.length + editGap * (labels.length - 1)) / 2;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            this.addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> this.runEdit(index))
                    .bounds(x, editY, editWidth, 18)
                    .build());
            x += editWidth + editGap;
        }
    }

    private void runEdit(int index) {
        switch (index) {
            case 0 -> this.rotate(false);
            case 1 -> this.rotate(true);
            case 2 -> this.flip(true);
            case 3 -> this.flip(false);
            case 4 -> this.beginCrop();
            case 5 -> this.beginPick();
            case 6 -> this.addToAlbum();
            case 7 -> this.clearAlbum();
            default -> this.resetEdits();
        }
    }

    /** 视频方块的控制按钮：暂停、循环、从头播放。 */
    private void addVideoControls() {
        int buttonWidth = 100;
        int gap = 8;
        int y = this.height - 58;
        int x = this.width / 2 - (buttonWidth * 3 + gap * 2) / 2;
        this.pauseButton = Button.builder(Component.literal(this.videoPaused ? "继续" : "暂停"),
                b -> this.togglePause()).bounds(x, y, buttonWidth, 18).build();
        this.addRenderableWidget(this.pauseButton);
        this.loopButton = Button.builder(Component.literal(this.videoLooping ? "循环：开" : "循环：关"),
                b -> this.toggleLoop()).bounds(x + buttonWidth + gap, y, buttonWidth, 18).build();
        this.addRenderableWidget(this.loopButton);
        this.addRenderableWidget(Button.builder(Component.literal("从头播放"), b -> this.restartVideo())
                .bounds(x + (buttonWidth + gap) * 2, y, buttonWidth, 18)
                .build());
    }

    private VideoBlockEntity currentVideoEntity() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        BlockEntity blockEntity = minecraft.level.getBlockEntity(this.pos);
        return blockEntity instanceof VideoBlockEntity video ? video : null;
    }

    private int videoSpeed() {
        return this.sliders.size() >= 6 ? this.sliders.get(5).value() : 100;
    }

    private void togglePause() {
        this.videoPaused = !this.videoPaused;
        if (this.pauseButton != null) {
            this.pauseButton.setMessage(Component.literal(this.videoPaused ? "继续" : "暂停"));
        }
        this.sendVideoControl(false);
        this.status = Component.literal(this.videoPaused ? "已暂停" : "继续播放");
    }

    private void toggleLoop() {
        this.videoLooping = !this.videoLooping;
        if (this.loopButton != null) {
            this.loopButton.setMessage(Component.literal(this.videoLooping ? "循环：开" : "循环：关"));
        }
        this.sendVideoControl(false);
        this.status = Component.literal(this.videoLooping ? "循环播放" : "播完停在最后一帧");
    }

    private void restartVideo() {
        this.videoPaused = false;
        if (this.pauseButton != null) {
            this.pauseButton.setMessage(Component.literal("暂停"));
        }
        this.sendVideoControl(true);
        this.status = Component.literal("从头播放");
    }

    private void sendVideoControl(boolean restart) {
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        ClientPlayNetworking.send(new com.photoparticles.network.VideoControlPayload(
                this.pos, this.videoSpeed(), this.videoLooping, this.videoPaused, restart));
    }

    /** 视频界面里拖动速度滑杆时立即下发，不必等发送按钮。 */
    private void onSpeedChanged(StyleSlider slider) {
        if (!this.video || this.sliders.size() < 6 || this.sliders.get(5) != slider) {
            return;
        }
        this.sendVideoControl(false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (this.sendButton != null) {
            this.sendButton.active = this.video ? this.selectedFile != null : this.pixels != null;
        }

        graphics.centeredText(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);
        graphics.text(this.font, this.currentDir == null ? "此电脑" : this.currentDir.getAbsolutePath(),
                this.listX, this.listTop - 12, 0xFF9A9A9A);

        // 左侧文件列表：外边框 + 内底色
        graphics.fill(this.listX - 2, this.listTop - 2, this.listX + this.listWidth + 2,
                this.listTop + this.listHeight + 2, 0xFF4A4A4A);
        graphics.fill(this.listX, this.listTop, this.listX + this.listWidth,
                this.listTop + this.listHeight, 0xFF141414);

        int visibleRows = Math.max(1, this.listHeight / ROW_HEIGHT);
        for (int i = 0; i < visibleRows; i++) {
            int index = this.scroll + i;
            if (index >= this.rows.size()) {
                break;
            }
            Row row = this.rows.get(index);
            int rowY = this.listTop + i * ROW_HEIGHT;
            boolean hovered = mouseX >= this.listX && mouseX < this.listX + this.listWidth
                    && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
            if (hovered) {
                graphics.fill(this.listX, rowY, this.listX + this.listWidth, rowY + ROW_HEIGHT, 0xFF333333);
            } else if (row.file.equals(this.selectedFile)) {
                graphics.fill(this.listX, rowY, this.listX + this.listWidth, rowY + ROW_HEIGHT, 0xFF26412A);
            }
            String label = row.directory ? "[目录] " + row.file.getName() : row.file.getName();
            String shown = this.font.plainSubstrByWidth(label, this.listWidth - 8);
            graphics.text(this.font, shown, this.listX + 4, rowY + 2, row.directory ? 0xFFE0C060 : 0xFFE8E8E8);
        }

        // 列表滚动条
        if (this.rows.size() > visibleRows) {
            int trackX = this.listX + this.listWidth - 3;
            int trackHeight = this.listHeight;
            int thumbHeight = Math.max(10, trackHeight * visibleRows / this.rows.size());
            int maxScroll = this.rows.size() - visibleRows;
            int thumbY = this.listTop + (trackHeight - thumbHeight) * this.scroll / Math.max(1, maxScroll);
            graphics.fill(trackX, this.listTop, trackX + 2, this.listTop + trackHeight, 0xFF2A2A2A);
            graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, 0xFF8A8A8A);
        }

        // 右侧预览框
        graphics.fill(this.previewX - 2, this.previewY - 2, this.previewX + this.previewSize + 2,
                this.previewY + this.previewSize + 2, 0xFF4A4A4A);
        graphics.fill(this.previewX, this.previewY, this.previewX + this.previewSize,
                this.previewY + this.previewSize, 0xFF141414);
        if (this.previewPixels != null) {
            int cell = Math.max(1, Math.min(this.previewSize / this.previewWidth, this.previewSize / this.previewHeight));
            int drawWidth = cell * this.previewWidth;
            int drawHeight = cell * this.previewHeight;
            int originX = this.previewX + (this.previewSize - drawWidth) / 2;
            int originY = this.previewY + (this.previewSize - drawHeight) / 2;
            for (int y = 0; y < this.previewHeight; y++) {
                for (int x = 0; x < this.previewWidth; x++) {
                    int color = this.previewPixels[y * this.previewWidth + x];
                    if ((color >>> 24) == 0) {
                        continue;
                    }
                    int px = originX + x * cell;
                    int py = originY + y * cell;
                    graphics.fill(px, py, px + cell, py + cell, color);
                }
            }
        }

        if (this.selecting) {
            int left = (int) Math.round(Math.min(this.selX0, this.selX1));
            int top = (int) Math.round(Math.min(this.selY0, this.selY1));
            int right = (int) Math.round(Math.max(this.selX0, this.selX1));
            int bottom = (int) Math.round(Math.max(this.selY0, this.selY1));
            graphics.fill(left, top, right, top + 1, 0xFFFFFFFF);
            graphics.fill(left, bottom - 1, right, bottom, 0xFFFFFFFF);
            graphics.fill(left, top, left + 1, bottom, 0xFFFFFFFF);
            graphics.fill(right - 1, top, right, bottom, 0xFFFFFFFF);
            graphics.fill(left, top, right, bottom, 0x30FFFFFF);
        }
        if (this.cropMode || this.pickMode) {
            int border = 0xFFFFC850;
            graphics.fill(this.previewX - 3, this.previewY - 3, this.previewX + this.previewSize + 3,
                    this.previewY - 2, border);
            graphics.fill(this.previewX - 3, this.previewY + this.previewSize + 2,
                    this.previewX + this.previewSize + 3, this.previewY + this.previewSize + 3, border);
            graphics.fill(this.previewX - 3, this.previewY - 3, this.previewX - 2,
                    this.previewY + this.previewSize + 3, border);
            graphics.fill(this.previewX + this.previewSize + 2, this.previewY - 3,
                    this.previewX + this.previewSize + 3, this.previewY + this.previewSize + 3, border);
        }

        int statusY = Math.min(this.previewY + this.previewSize + 6, this.stylePanelTop - 10);
        graphics.centeredText(this.font, this.status, this.previewX + this.previewSize / 2,
                statusY, 0xFFD0D0D0);

        com.photoparticles.client.video.VideoJobs.Job job = com.photoparticles.client.video.VideoJobs.active();
        if (job != null) {
            int barWidth = this.previewSize;
            int barY = this.stylePanelTop - 24;
            graphics.fill(this.previewX, barY, this.previewX + barWidth, barY + 6, 0xFF2A2A2A);
            graphics.fill(this.previewX, barY,
                    this.previewX + (int) (barWidth * job.progress()), barY + 6, 0xFF5FBF6A);
            graphics.centeredText(this.font, job.text(), this.previewX + barWidth / 2, barY - 10, 0xFFE0E0E0);
        }

        for (StyleSlider slider : this.sliders) {
            slider.render(graphics, mouseX, mouseY);
        }

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) {
            return true;
        }
        if (event.button() != 0) {
            return false;
        }
        double mouseX = event.x();
        double mouseY = event.y();

        for (StyleSlider slider : this.sliders) {
            if (slider.contains(mouseX, mouseY)) {
                slider.setFromMouse(mouseX);
                this.onSpeedChanged(slider);
                return true;
            }
        }

        if (!this.video && this.pixels != null && insidePreview(mouseX, mouseY)) {
            if (this.pickMode) {
                this.pickColor(mouseX, mouseY);
                return true;
            }
            if (this.cropMode) {
                this.selecting = true;
                this.selStartX = this.clampPreviewX(mouseX);
                this.selStartY = this.clampPreviewY(mouseY);
                this.selX0 = this.selStartX;
                this.selY0 = this.selStartY;
                this.selX1 = this.selStartX;
                this.selY1 = this.selStartY;
                return true;
            }
        }

        if (mouseX < this.listX || mouseX >= this.listX + this.listWidth
                || mouseY < this.listTop || mouseY >= this.listTop + this.listHeight) {
            return false;
        }
        int visibleRows = Math.max(1, this.listHeight / ROW_HEIGHT);
        int index = this.scroll + (int) ((mouseY - this.listTop) / ROW_HEIGHT);
        if (index < 0 || index >= this.rows.size() || index >= this.scroll + visibleRows) {
            return false;
        }
        Row row = this.rows.get(index);
        if (row.directory) {
            this.currentDir = row.file;
            this.scroll = 0;
            this.refresh();
        } else {
            this.selectedFile = row.file;
            if (this.video && com.photoparticles.client.video.VideoTranscoder.isVideoFile(row.file)) {
                this.pixels = null;
                this.previewPixels = null;
                this.status = Component.literal("视频文件，点“发送到方块”后在后台解析");
            } else {
                this.loadImage(row.file);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        for (StyleSlider slider : this.sliders) {
            if (slider.contains(mouseX, mouseY)) {
                slider.adjust((int) Math.signum(scrollY));
                this.onSpeedChanged(slider);
                return true;
            }
        }
        if (mouseX >= this.listX && mouseX < this.listX + this.listWidth
                && mouseY >= this.listTop && mouseY < this.listTop + this.listHeight) {
            int visibleRows = Math.max(1, this.listHeight / ROW_HEIGHT);
            int maxScroll = Math.max(0, this.rows.size() - visibleRows);
            this.scroll = Math.max(0, Math.min(maxScroll, this.scroll - (int) Math.signum(scrollY)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (this.selecting) {
            this.selX1 = this.clampPreviewX(event.x());
            this.selY1 = this.clampPreviewY(event.y());
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.selecting) {
            this.selecting = false;
            this.applyCrop();
            return true;
        }
        return super.mouseReleased(event);
    }

    private int previewCell() {
        if (this.previewPixels == null || this.previewWidth <= 0 || this.previewHeight <= 0) {
            return 1;
        }
        return Math.max(1, Math.min(this.previewSize / this.previewWidth, this.previewSize / this.previewHeight));
    }

    private int previewDrawX() {
        return this.previewX + (this.previewSize - this.previewCell() * this.previewWidth) / 2;
    }

    private int previewDrawY() {
        return this.previewY + (this.previewSize - this.previewCell() * this.previewHeight) / 2;
    }

    private boolean insidePreview(double mouseX, double mouseY) {
        if (this.previewPixels == null) {
            return false;
        }
        int cell = this.previewCell();
        int left = this.previewDrawX();
        int top = this.previewDrawY();
        return mouseX >= left && mouseX < left + cell * this.previewWidth
                && mouseY >= top && mouseY < top + cell * this.previewHeight;
    }

    private double clampPreviewX(double mouseX) {
        int left = this.previewDrawX();
        int right = left + this.previewCell() * this.previewWidth;
        return Math.max(left, Math.min(right, mouseX));
    }

    private double clampPreviewY(double mouseY) {
        int top = this.previewDrawY();
        int bottom = top + this.previewCell() * this.previewHeight;
        return Math.max(top, Math.min(bottom, mouseY));
    }

    private void beginCrop() {
        if (this.pixels == null) {
            this.status = Component.literal("先选一张图片再裁剪");
            return;
        }
        this.cropMode = true;
        this.pickMode = false;
        this.status = Component.literal("在预览里拖出要保留的区域");
    }

    private void beginPick() {
        if (this.pixels == null) {
            this.status = Component.literal("先选一张图片再取色");
            return;
        }
        this.pickMode = true;
        this.cropMode = false;
        this.status = Component.literal("点预览里的颜色，把它变透明");
    }

    private void applyCrop() {
        this.cropMode = false;
        if (this.pixels == null || this.previewPixels == null) {
            return;
        }
        int cell = this.previewCell();
        int drawX = this.previewDrawX();
        int drawY = this.previewDrawY();
        int px0 = (int) Math.floor((Math.min(this.selX0, this.selX1) - drawX) / cell);
        int px1 = (int) Math.ceil((Math.max(this.selX0, this.selX1) - drawX) / cell);
        int py0 = (int) Math.floor((Math.min(this.selY0, this.selY1) - drawY) / cell);
        int py1 = (int) Math.ceil((Math.max(this.selY0, this.selY1) - drawY) / cell);
        px0 = Math.max(0, Math.min(this.previewWidth, px0));
        px1 = Math.max(0, Math.min(this.previewWidth, px1));
        py0 = Math.max(0, Math.min(this.previewHeight, py0));
        py1 = Math.max(0, Math.min(this.previewHeight, py1));
        if (px1 - px0 < 2 || py1 - py0 < 2) {
            this.status = Component.literal("选中的区域太小");
            return;
        }
        int x0 = px0 * this.imageWidth / this.previewWidth;
        int x1 = Math.max(x0 + 1, px1 * this.imageWidth / this.previewWidth);
        int y0 = py0 * this.imageHeight / this.previewHeight;
        int y1 = Math.max(y0 + 1, py1 * this.imageHeight / this.previewHeight);
        x1 = Math.min(this.imageWidth, x1);
        y1 = Math.min(this.imageHeight, y1);
        int width = x1 - x0;
        int height = y1 - y0;
        if (width <= 0 || height <= 0) {
            return;
        }
        int[] cropped = new int[width * height];
        for (int y = 0; y < height; y++) {
            System.arraycopy(this.pixels, (y0 + y) * this.imageWidth + x0, cropped, y * width, width);
        }
        this.imageWidth = width;
        this.imageHeight = height;
        this.pixels = cropped;
        this.afterEdit("已裁剪");
    }

    private void pickColor(double mouseX, double mouseY) {
        this.pickMode = false;
        int cell = this.previewCell();
        int px = (int) ((mouseX - this.previewDrawX()) / cell);
        int py = (int) ((mouseY - this.previewDrawY()) / cell);
        px = Math.max(0, Math.min(this.previewWidth - 1, px));
        py = Math.max(0, Math.min(this.previewHeight - 1, py));
        int imageX = Math.min(this.imageWidth - 1, px * this.imageWidth / Math.max(1, this.previewWidth));
        int imageY = Math.min(this.imageHeight - 1, py * this.imageHeight / Math.max(1, this.previewHeight));
        int target = this.pixels[imageY * this.imageWidth + imageX];
        int removed = 0;
        for (int i = 0; i < this.pixels.length; i++) {
            int value = this.pixels[i];
            if ((value >>> 24) == 0) {
                continue;
            }
            int distance = Math.abs(((value >>> 16) & 0xFF) - ((target >>> 16) & 0xFF))
                    + Math.abs(((value >>> 8) & 0xFF) - ((target >>> 8) & 0xFF))
                    + Math.abs((value & 0xFF) - (target & 0xFF));
            if (distance <= 48) {
                this.pixels[i] = value & 0x00FFFFFF;
                removed++;
            }
        }
        this.afterEdit("已把 " + removed + " 个像素变透明");
    }

    private void rotate(boolean clockwise) {
        if (!this.requirePixels()) {
            return;
        }
        int width = this.imageWidth;
        int height = this.imageHeight;
        int[] rotated = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int newX = clockwise ? height - 1 - y : y;
                int newY = clockwise ? x : width - 1 - x;
                rotated[newY * height + newX] = this.pixels[y * width + x];
            }
        }
        this.imageWidth = height;
        this.imageHeight = width;
        this.pixels = rotated;
        this.afterEdit(clockwise ? "已右转 90°" : "已左转 90°");
    }

    private void flip(boolean horizontal) {
        if (!this.requirePixels()) {
            return;
        }
        int width = this.imageWidth;
        int height = this.imageHeight;
        int[] flipped = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int sourceX = horizontal ? width - 1 - x : x;
                int sourceY = horizontal ? y : height - 1 - y;
                flipped[y * width + x] = this.pixels[sourceY * width + sourceX];
            }
        }
        this.pixels = flipped;
        this.afterEdit(horizontal ? "已水平翻转" : "已垂直翻转");
    }

    private void addToAlbum() {
        if (!this.requirePixels()) {
            return;
        }
        if (this.album.size() >= PhotoBlockEntity.MAX_FRAMES) {
            this.status = Component.literal("相册最多 " + PhotoBlockEntity.MAX_FRAMES + " 张");
            return;
        }
        this.album.add(shrinkFrame(this.pixels, this.imageWidth, this.imageHeight));
        this.status = Component.literal("相册已有 " + this.album.size() + " 张，点“发送到方块”上传");
    }

    /** 相册每帧最多 256 像素，保证多张一起同步时不会撑爆方块更新包。 */
    private static PhotoBlockEntity.Frame shrinkFrame(int[] source, int width, int height) {
        int maxSide = 256;
        if (Math.max(width, height) <= maxSide) {
            return new PhotoBlockEntity.Frame(width, height, source.clone());
        }
        double factor = (double) maxSide / Math.max(width, height);
        int newWidth = Math.max(1, (int) Math.round(width * factor));
        int newHeight = Math.max(1, (int) Math.round(height * factor));
        int[] out = new int[newWidth * newHeight];
        for (int y = 0; y < newHeight; y++) {
            int y0 = (int) ((long) y * height / newHeight);
            int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * height / newHeight));
            for (int x = 0; x < newWidth; x++) {
                int x0 = (int) ((long) x * width / newWidth);
                int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * width / newWidth));
                long r = 0;
                long g = 0;
                long b = 0;
                long a = 0;
                int count = 0;
                for (int sy = y0; sy < y1; sy++) {
                    int row = sy * width;
                    for (int sx = x0; sx < x1; sx++) {
                        int value = source[row + sx];
                        a += (value >>> 24) & 0xFF;
                        r += (value >>> 16) & 0xFF;
                        g += (value >>> 8) & 0xFF;
                        b += value & 0xFF;
                        count++;
                    }
                }
                out[y * newWidth + x] = (int) (a / count) << 24 | (int) (r / count) << 16
                        | (int) (g / count) << 8 | (int) (b / count);
            }
        }
        return new PhotoBlockEntity.Frame(newWidth, newHeight, out);
    }

    private void clearAlbum() {
        this.album.clear();
        this.status = Component.literal("相册已清空");
    }

    private int currentIntervalTicks() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            BlockEntity blockEntity = minecraft.level.getBlockEntity(this.pos);
            if (blockEntity instanceof PhotoBlockEntity photo) {
                return photo.getIntervalTicks();
            }
        }
        return 60;
    }

    private int intervalSeconds() {
        return this.sliders.size() >= 6 ? this.sliders.get(5).value() : 3;
    }

    private void resetEdits() {        if (this.sourcePixels == null) {
            this.status = Component.literal("没有可还原的图片");
            return;
        }
        this.pixels = this.sourcePixels.clone();
        this.imageWidth = this.sourceWidth;
        this.imageHeight = this.sourceHeight;
        this.cropMode = false;
        this.pickMode = false;
        this.afterEdit("已还原到原图");
    }

    private boolean requirePixels() {
        if (this.pixels == null) {
            this.status = Component.literal("先选一张图片再编辑");
            return false;
        }
        return true;
    }

    private void afterEdit(String message) {
        this.buildPreview();
        this.status = Component.literal(message + "  " + this.imageWidth + " x " + this.imageHeight);
    }

    private void goUp() {
        if (this.currentDir == null) {
            return;
        }
        File parent = this.currentDir.getParentFile();
        this.currentDir = parent;
        this.scroll = 0;
        this.refresh();
    }

    private void refresh() {
        this.rows.clear();
        if (this.currentDir == null) {
            // 第一层显示所有磁盘分区
            for (File root : File.listRoots()) {
                this.rows.add(new Row(root, true));
            }
            this.status = Component.literal("选择磁盘");
            return;
        }
        File[] entries = this.currentDir.listFiles();
        if (entries == null) {
            this.status = Component.literal("无法访问该目录");
            return;
        }
        Arrays.sort(entries, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File entry : entries) {
            if (this.rows.size() >= MAX_ENTRIES) {
                break;
            }
            if (entry.isDirectory()) {
                this.rows.add(new Row(entry, true));
            } else if (isImage(entry)) {
                this.rows.add(new Row(entry, false));
            }
        }
        this.status = Component.literal("共 " + this.rows.size() + " 项");
    }

    private boolean isImage(File file) {
        String name = file.getName().toLowerCase();
        String[] extensions = this.video ? VIDEO_EXTENSIONS : IMAGE_EXTENSIONS;
        for (String extension : extensions) {
            if (name.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    private void loadImage(File file) {
        if (!PhotoBlockRenderer.imageSupportAvailable()) {
            this.status = Component.literal("当前运行环境缺少图片解码能力，只能显示方块模型");
            return;
        }
        this.status = Component.literal("解析中…");
        this.pixels = null;
        this.previewPixels = null;
        PhotoParticlesClient.runAsync(() -> this.decode(file));
    }

    /** 在后台线程读图并缩放，结果回到主线程更新界面。 */
    private void decode(File file) {
        int newWidth;
        int newHeight;
        int[] result;
        try {
            BufferedImage source = ImageIO.read(file);
            if (source == null) {
                Minecraft.getInstance().execute(() -> this.status = Component.literal("不支持的图片格式"));
                return;
            }
            int srcWidth = source.getWidth();
            int srcHeight = source.getHeight();
            double scale = Math.min(1.0D, (double) MAX_SIDE / Math.max(srcWidth, srcHeight));
            newWidth = Math.max(1, (int) Math.round(srcWidth * scale));
            newHeight = Math.max(1, (int) Math.round(srcHeight * scale));
            result = new int[newWidth * newHeight];
            int[] row = new int[srcWidth];
            for (int y = 0; y < newHeight; y++) {
                int y0 = (int) ((long) y * srcHeight / newHeight);
                int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * srcHeight / newHeight));
                for (int x = 0; x < newWidth; x++) {
                    int x0 = (int) ((long) x * srcWidth / newWidth);
                    int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * srcWidth / newWidth));
                    result[y * newWidth + x] = average(source, x0, y0, x1, y1, row);
                }
            }
        } catch (Throwable e) {
            Minecraft.getInstance().execute(() -> this.status = Component.literal("图片读取失败"));
            return;
        }
        int width = newWidth;
        int height = newHeight;
        int[] decoded = result;
        Minecraft.getInstance().execute(() -> {
            if (!file.equals(this.selectedFile)) {
                return;
            }
            this.imageWidth = width;
            this.imageHeight = height;
            this.pixels = decoded;
            this.sourcePixels = decoded.clone();
            this.sourceWidth = width;
            this.sourceHeight = height;
            this.cropMode = false;
            this.pickMode = false;
            this.buildPreview();
            this.status = Component.literal("已解析 " + width + " x " + height + " 像素");
        });
    }

    /** 预览只画缩小后的副本，避免每帧绘制几万个方块。 */
    private void buildPreview() {
        if (this.pixels == null || this.imageWidth <= 0 || this.imageHeight <= 0) {
            this.previewPixels = null;
            return;
        }
        int cap = 128;
        double scale = Math.min(1.0D, (double) cap / Math.max(this.imageWidth, this.imageHeight));
        int width = Math.max(1, (int) Math.round(this.imageWidth * scale));
        int height = Math.max(1, (int) Math.round(this.imageHeight * scale));
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int sourceY = Math.min(this.imageHeight - 1, y * this.imageHeight / height);
            for (int x = 0; x < width; x++) {
                int sourceX = Math.min(this.imageWidth - 1, x * this.imageWidth / width);
                out[y * width + x] = this.pixels[sourceY * this.imageWidth + sourceX];
            }
        }
        this.previewWidth = width;
        this.previewHeight = height;
        this.previewPixels = out;
    }

    /** 缩小图片时取区域平均，比直接抽样更干净，放大后不容易出现噪点。 */
    private static int average(BufferedImage source, int x0, int y0, int x1, int y1, int[] row) {
        long r = 0;
        long g = 0;
        long b = 0;
        long a = 0;
        int count = 0;
        for (int y = y0; y < y1; y++) {
            source.getRGB(x0, y, x1 - x0, 1, row, 0, source.getWidth());
            for (int i = 0; i < x1 - x0; i++) {
                int value = row[i];
                a += (value >>> 24) & 0xFF;
                r += (value >>> 16) & 0xFF;
                g += (value >>> 8) & 0xFF;
                b += value & 0xFF;
                count++;
            }
        }
        if (count == 0) {
            return 0;
        }
        return (int) (a / count) << 24 | (int) (r / count) << 16 | (int) (g / count) << 8 | (int) (b / count);
    }

    private MediaStyle currentStyle() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return MediaStyle.DEFAULT;
        }
        BlockEntity blockEntity = minecraft.level.getBlockEntity(this.pos);
        if (blockEntity instanceof PhotoBlockEntity photo) {
            return photo.getStyle();
        }
        if (blockEntity instanceof VideoBlockEntity videoEntity) {
            return videoEntity.getStyle();
        }
        return MediaStyle.DEFAULT;
    }

    private MediaStyle style() {
        int brightness = MediaStyle.DEFAULT.brightness();
        int opacity = MediaStyle.DEFAULT.opacity();
        int scale = MediaStyle.DEFAULT.scale();
        int offsetX = MediaStyle.DEFAULT.offsetX();
        int offsetY = MediaStyle.DEFAULT.offsetY();
        if (this.sliders.size() >= 5) {
            brightness = this.sliders.get(0).value();
            opacity = this.sliders.get(1).value();
            scale = this.sliders.get(2).value();
            offsetX = this.sliders.get(3).value();
            offsetY = this.sliders.get(4).value();
        }
        return new MediaStyle(brightness, opacity, scale, offsetX, offsetY);
    }

    private void applyStyle() {
        if (Minecraft.getInstance().getConnection() == null) {
            this.status = Component.literal("未连接服务器");
            return;
        }
        ClientPlayNetworking.send(new StylePayload(this.pos, this.style()));
        this.status = Component.literal("样式已应用");
    }

    private void send() {
        if (this.video) {
            if (this.selectedFile == null) {
                this.status = Component.literal("请先在左侧选择 GIF 或 MP4 文件");
                return;
            }
            // 视频数据单独上传，样式先走小包同步
            ClientPlayNetworking.send(new StylePayload(this.pos, this.style()));
            com.photoparticles.client.video.VideoJobs.start(this.pos, this.selectedFile);
            this.onClose();
            return;
        }
        if (!this.album.isEmpty()) {
            long totalPixels = 0L;
            for (PhotoBlockEntity.Frame frame : this.album) {
                totalPixels += (long) frame.width() * frame.height();
            }
            if (totalPixels > 4L * MAX_SIDE * MAX_SIDE) {
                this.status = Component.literal("相册总像素太大，删掉几张再试");
                return;
            }
            ClientPlayNetworking.send(new com.photoparticles.network.AlbumPayload(
                    this.pos, this.intervalSeconds() * 20, new ArrayList<>(this.album), this.style()));
            this.onClose();
            return;
        }
        if (this.pixels == null) {
            this.status = Component.literal("请先在左侧选择图片");
            return;
        }
        ClientPlayNetworking.send(new UploadPhotoPayload(this.pos, this.imageWidth, this.imageHeight,
                this.pixels, this.style()));
        this.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record Row(File file, boolean directory) {
    }

    /** 界面里的样式滑杆：点击轨道设置数值，滚轮微调。 */
    private final class StyleSlider {
        private final int x;
        private final int y;
        private final int width;
        private final String label;
        private final int min;
        private final int max;
        private final String suffix;
        private int value;

        private StyleSlider(int x, int y, int width, String label, int min, int max, int value, String suffix) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.label = label;
            this.min = min;
            this.max = max;
            this.value = Math.max(min, Math.min(max, value));
            this.suffix = suffix;
        }

        private int value() {
            return this.value;
        }

        private int trackX() {
            return this.x + 56;
        }

        private int trackWidth() {
            return Math.max(20, this.width - 56 - 38);
        }

        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX < this.x + this.width
                    && mouseY >= this.y && mouseY < this.y + SLIDER_HEIGHT - 2;
        }

        private void setFromMouse(double mouseX) {
            double fraction = (mouseX - this.trackX()) / this.trackWidth();
            fraction = Math.max(0.0D, Math.min(1.0D, fraction));
            this.value = (int) Math.round(this.min + fraction * (this.max - this.min));
        }

        private void adjust(int step) {
            int delta = this.max - this.min > 100 ? 2 : 1;
            this.value = Math.max(this.min, Math.min(this.max, this.value + step * delta));
        }

        private void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
            boolean hovered = this.contains(mouseX, mouseY);
            int textColor = hovered ? 0xFFFFFFFF : 0xFFC8C8C8;
            graphics.text(PhotoUploadScreen.this.font, this.label, this.x, this.y + 2, textColor);
            int trackX = this.trackX();
            int trackWidth = this.trackWidth();
            int barY = this.y + 4;
            graphics.fill(trackX, barY, trackX + trackWidth, barY + 5, 0xFF2A2A2A);
            double fraction = (double) (this.value - this.min) / Math.max(1, this.max - this.min);
            int filled = (int) Math.round(trackWidth * fraction);
            graphics.fill(trackX, barY, trackX + filled, barY + 5, 0xFF5FBF6A);
            graphics.fill(trackX + Math.max(0, filled - 2), barY - 1,
                    trackX + Math.min(trackWidth, filled + 2), barY + 6, 0xFFE0E0E0);
            String shown = this.value + (this.suffix.isEmpty() ? "" : this.suffix);
            graphics.text(PhotoUploadScreen.this.font, shown,
                    this.x + this.width - PhotoUploadScreen.this.font.width(shown), this.y + 2, textColor);
        }
    }
}
