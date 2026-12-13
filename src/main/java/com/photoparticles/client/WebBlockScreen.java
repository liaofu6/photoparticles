package com.photoparticles.client;

import com.photoparticles.block.MediaStyle;
import com.photoparticles.block.WebBlockEntity;
import com.photoparticles.client.render.PhotoBlockRenderer;
import com.photoparticles.client.web.WebCapture;
import com.photoparticles.network.WebUploadPayload;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 网页方块界面：填网址、调滚动位置/刷新间隔/渲染宽度，抓取后发送到方块。
 */
public class WebBlockScreen extends Screen {
    private static final int SLIDER_HEIGHT = 16;

    private final BlockPos pos;
    private final List<Slider> sliders = new ArrayList<>();
    private EditBox urlBox;
    private Component status = Component.literal("填入网址后点“刷新预览”");
    private int[] pixels;
    private int imageWidth;
    private int imageHeight;
    private int[] previewPixels;
    private int previewWidth;
    private int previewHeight;
    private boolean capturing;

    private int previewX;
    private int previewY;
    private int previewSize;
    private int contentBottom;

    public WebBlockScreen(BlockPos pos) {
        super(Component.literal("网页方块"));
        this.pos = pos;
    }

    @Override
    protected void init() {
        WebBlockEntity web = this.entity();
        int margin = 20;
        int contentTop = 64;
        this.contentBottom = this.height - 80;

        this.urlBox = new EditBox(this.font, margin, 36, this.width - margin * 2, 20, Component.literal("网址"));
        this.urlBox.setValue(web == null ? "" : web.getUrl());
        this.addRenderableWidget(this.urlBox);

        int areaHeight = Math.max(80, this.contentBottom - contentTop);
        this.previewSize = Math.max(60, Math.min((int) ((this.width - margin * 2) * 0.55D), areaHeight - 16));
        this.previewX = margin;
        this.previewY = contentTop + Math.max(0, (areaHeight - 16 - this.previewSize) / 2);

        int columnX = this.previewX + this.previewSize + 18;
        int columnWidth = Math.max(90, this.width - margin - columnX);
        int scroll = web == null ? 0 : Math.round(web.getScrollPermille() / 10.0F);
        int refresh = web == null ? 0 : web.getRefreshSeconds();
        int renderWidth = web == null ? 512 : web.getRenderWidth();
        this.sliders.clear();
        this.sliders.add(new Slider(columnX, contentTop, columnWidth, "滚动位置", 0, 100, scroll, "%"));
        this.sliders.add(new Slider(columnX, contentTop + SLIDER_HEIGHT, columnWidth, "刷新间隔", 0, 60, refresh, "s"));
        this.sliders.add(new Slider(columnX, contentTop + SLIDER_HEIGHT * 2, columnWidth, "渲染宽度", 192, 1024,
                renderWidth, "px"));

        int buttonWidth = 100;
        int gap = 8;
        int buttonY = this.height - 34;
        int startX = this.width / 2 - (buttonWidth * 3 + gap * 2) / 2;
        this.addRenderableWidget(Button.builder(Component.literal("刷新预览"), b -> this.refresh())
                .bounds(startX, buttonY, buttonWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("发送到方块"), b -> this.send())
                .bounds(startX + buttonWidth + gap, buttonY, buttonWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("关闭"), b -> this.onClose())
                .bounds(startX + (buttonWidth + gap) * 2, buttonY, buttonWidth, 20).build());

        if (web != null && !web.getUrl().isEmpty()) {
            this.status = Component.literal("上次画面 " + web.getImageWidth() + " x " + web.getImageHeight()
                    + "，可刷新重抓");
            WebImageCache.Entry cached = WebImageCache.get(this.pos);
            if (cached != null && cached.version() == web.getImageVersion()) {
                this.pixels = cached.pixels().clone();
                this.imageWidth = cached.width();
                this.imageHeight = cached.height();
                this.buildPreview();
            } else if (web.getImageWidth() > 0) {
                WebImageCache.request(this.pos);
            }
        }
    }

    private WebBlockEntity entity() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        BlockEntity blockEntity = minecraft.level.getBlockEntity(this.pos);
        return blockEntity instanceof WebBlockEntity web ? web : null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, this.title, this.width / 2, 16, 0xFFFFFFFF);
        graphics.fill(this.previewX - 2, this.previewY - 2, this.previewX + this.previewSize + 2,
                this.previewY + this.previewSize + 2, 0xFF4A4A4A);
        graphics.fill(this.previewX, this.previewY, this.previewX + this.previewSize,
                this.previewY + this.previewSize, 0xFF141414);
        if (this.previewPixels != null && this.previewWidth > 0 && this.previewHeight > 0) {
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
        int statusY = Math.min(this.previewY + this.previewSize + 8, this.contentBottom - 4);
        graphics.centeredText(this.font, this.status, this.previewX + this.previewSize / 2, statusY, 0xFFD0D0D0);

        for (Slider slider : this.sliders) {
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
        for (Slider slider : this.sliders) {
            if (slider.contains(event.x(), event.y())) {
                slider.setFromMouse(event.x());
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        for (Slider slider : this.sliders) {
            if (slider.contains(mouseX, mouseY)) {
                slider.adjust((int) Math.signum(scrollY));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private String normalizedUrl() {
        String url = this.urlBox == null ? "" : this.urlBox.getValue().trim();
        if (url.isEmpty()) {
            return "";
        }
        String lower = url.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("file://")
                || lower.startsWith("about:")) {
            return url;
        }
        return "https://" + url;
    }

    private int renderWidth() {
        return this.sliders.size() >= 3 ? this.sliders.get(2).value() : 512;
    }

    private int refreshSeconds() {
        return this.sliders.size() >= 2 ? this.sliders.get(1).value() : 0;
    }

    private int scrollPercent() {
        return this.sliders.isEmpty() ? 0 : this.sliders.get(0).value();
    }

    private void refresh() {
        if (this.capturing) {
            return;
        }
        String url = this.normalizedUrl();
        if (url.isEmpty()) {
            this.status = Component.literal("先填一个网址");
            return;
        }
        if (!PhotoBlockRenderer.imageSupportAvailable()) {
            this.status = Component.literal("当前运行环境缺少图片解码能力");
            return;
        }
        if (!WebCapture.supported()) {
            this.status = Component.literal("没有找到 Edge 或 Chrome，无法渲染网页");
            return;
        }
        this.capturing = true;
        this.status = Component.literal("正在渲染网页…");
        int width = this.renderWidth();
        int height = Math.max(144, (int) Math.round(width * 0.75D));
        WebCapture.capture(url, width, height, this.scrollPercent() / 100.0D)
                .whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
                    this.capturing = false;
                    if (error != null || result == null) {
                        this.status = Component.literal("渲染失败：" + WebCapture.lastError());
                        return;
                    }
                    this.pixels = result.pixels();
                    this.imageWidth = result.width();
                    this.imageHeight = result.height();
                    this.buildPreview();
                    this.status = Component.literal("已抓取 " + this.imageWidth + " x " + this.imageHeight);
                }));
    }

    /** 预览只保留缩小副本，界面刷新时不用逐像素画原图。 */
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

    private void send() {
        if (this.pixels == null) {
            this.status = Component.literal("先点“刷新预览”抓到画面");
            return;
        }
        String url = this.normalizedUrl();
        if (url.isEmpty()) {
            return;
        }
        if (Minecraft.getInstance().getConnection() == null) {
            this.status = Component.literal("未连接服务器");
            return;
        }
        ClientPlayNetworking.send(new WebUploadPayload(this.pos, url, this.scrollPercent() * 10,
                this.refreshSeconds(), this.renderWidth(), this.imageWidth, this.imageHeight,
                this.pixels, MediaStyle.DEFAULT));
        this.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class Slider {
        private final int x;
        private final int y;
        private final int width;
        private final String label;
        private final int min;
        private final int max;
        private final String suffix;
        private int value;

        private Slider(int x, int y, int width, String label, int min, int max, int value, String suffix) {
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
            return this.x + 52;
        }

        private int trackWidth() {
            return Math.max(20, this.width - 52 - 44);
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
            int delta = this.max - this.min > 200 ? 8 : 1;
            this.value = Math.max(this.min, Math.min(this.max, this.value + step * delta));
        }

        private void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
            boolean hovered = this.contains(mouseX, mouseY);
            int color = hovered ? 0xFFFFFFFF : 0xFFC8C8C8;
            graphics.text(WebBlockScreen.this.font, this.label, this.x, this.y + 2, color);
            int trackX = this.trackX();
            int trackWidth = this.trackWidth();
            int barY = this.y + 4;
            graphics.fill(trackX, barY, trackX + trackWidth, barY + 5, 0xFF2A2A2A);
            double fraction = (double) (this.value - this.min) / Math.max(1, this.max - this.min);
            int filled = (int) Math.round(trackWidth * fraction);
            graphics.fill(trackX, barY, trackX + filled, barY + 5, 0xFF5FBF6A);
            graphics.fill(trackX + Math.max(0, filled - 2), barY - 1,
                    trackX + Math.min(trackWidth, filled + 2), barY + 6, 0xFFE0E0E0);
            String shown = this.value + this.suffix;
            graphics.text(WebBlockScreen.this.font, shown,
                    this.x + this.width - WebBlockScreen.this.font.width(shown), this.y + 2, color);
        }
    }
}
