package com.photoparticles.block;

import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 照片方块和视频方块共用的显示样式。
 * 数值都用整数百分比保存，避免浮点在存档和网络包之间来回转换时出现误差。
 */
public record MediaStyle(int brightness, int opacity, int scale, int offsetX, int offsetY) {
    public static final MediaStyle DEFAULT = new MediaStyle(100, 100, 100, 0, 0);

    public static final int MIN_BRIGHTNESS = 0;
    public static final int MAX_BRIGHTNESS = 200;
    public static final int MIN_OPACITY = 0;
    public static final int MAX_OPACITY = 100;
    public static final int MIN_SCALE = 10;
    public static final int MAX_SCALE = 400;
    public static final int MIN_OFFSET = -200;
    public static final int MAX_OFFSET = 200;

    public MediaStyle {
        brightness = clamp(brightness, MIN_BRIGHTNESS, MAX_BRIGHTNESS);
        opacity = clamp(opacity, MIN_OPACITY, MAX_OPACITY);
        scale = clamp(scale, MIN_SCALE, MAX_SCALE);
        offsetX = clamp(offsetX, MIN_OFFSET, MAX_OFFSET);
        offsetY = clamp(offsetY, MIN_OFFSET, MAX_OFFSET);
    }

    public static MediaStyle read(ValueInput input) {
        return new MediaStyle(
                input.getIntOr("Brightness", DEFAULT.brightness),
                input.getIntOr("Opacity", DEFAULT.opacity),
                input.getIntOr("Scale", DEFAULT.scale),
                input.getIntOr("OffsetX", DEFAULT.offsetX),
                input.getIntOr("OffsetY", DEFAULT.offsetY));
    }

    public void write(ValueOutput output) {
        output.putInt("Brightness", brightness);
        output.putInt("Opacity", opacity);
        output.putInt("Scale", scale);
        output.putInt("OffsetX", offsetX);
        output.putInt("OffsetY", offsetY);
    }

    /** 顶点颜色：RGB 用来整体提亮/压暗，A 用来控制不透明度。 */
    public int vertexColor() {
        int alpha = Math.round(opacity * 255.0F / MAX_OPACITY);
        int level = Math.min(255, Math.round(brightness * 255.0F / 100.0F));
        return (alpha << 24) | (level << 16) | (level << 8) | level;
    }

    public double scaleFactor() {
        return scale / 100.0D;
    }

    public double offsetBlocksX() {
        return offsetX / 100.0D;
    }

    public double offsetBlocksY() {
        return offsetY / 100.0D;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
