package com.photoparticles.block;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class PhotoBlockEntity extends BlockEntity {
    public static final int MAX_SIDE = 384;
    /** 网页方块的截图可以更大，方块里的帧校验要放宽到这个尺寸。 */
    public static final int MAX_FRAME_SIDE = 1024;
    public static final int MAX_FRAMES = 8;
    public static final int MIN_INTERVAL_TICKS = 20;
    public static final int MAX_INTERVAL_TICKS = 400;
    private static final int[] EMPTY = new int[0];

    /** 一帧画面。多帧按 intervalTicks 轮播，单张图片就是只有一帧的相册。 */
    public record Frame(int width, int height, int[] pixels) {
        public boolean isValid() {
            return width > 0 && height > 0 && width <= MAX_FRAME_SIDE && height <= MAX_FRAME_SIDE
                    && pixels != null && pixels.length == width * height;
        }
    }

    private final List<Frame> frames = new ArrayList<>();
    private int intervalTicks = 60;
    private int facing = Direction.SOUTH.get2DDataValue();
    private MediaStyle style = MediaStyle.DEFAULT;
    private long lastParticleTick = Long.MIN_VALUE;

    public PhotoBlockEntity(BlockPos pos, BlockState state) {
        this(PhotoBlockEntities.PHOTO_BLOCK_ENTITY, pos, state);
    }

    protected PhotoBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                               BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("FrameCount", frames.size());
        output.putInt("IntervalTicks", intervalTicks);
        for (int i = 0; i < frames.size(); i++) {
            Frame frame = frames.get(i);
            output.putInt("FrameWidth" + i, frame.width());
            output.putInt("FrameHeight" + i, frame.height());
            output.putIntArray("FramePixels" + i, frame.pixels());
        }
        output.putInt("Facing", facing);
        style.write(output);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        frames.clear();
        intervalTicks = clampInterval(input.getIntOr("IntervalTicks", 60));
        facing = input.getIntOr("Facing", Direction.SOUTH.get2DDataValue()) & 3;
        style = MediaStyle.read(input);

        int count = input.getIntOr("FrameCount", -1);
        if (count >= 0) {
            int limit = Math.min(count, MAX_FRAMES);
            for (int i = 0; i < limit; i++) {
                int width = input.getIntOr("FrameWidth" + i, 0);
                int height = input.getIntOr("FrameHeight" + i, 0);
                int[] pixels = input.getIntArray("FramePixels" + i).orElse(EMPTY);
                Frame frame = new Frame(width, height, pixels);
                if (frame.isValid()) {
                    frames.add(frame);
                }
            }
        } else {
            // 0.4.0 及更早的存档只有单张图片
            int width = input.getIntOr("Width", 0);
            int height = input.getIntOr("Height", 0);
            int[] pixels = input.getIntArray("Pixels").orElse(EMPTY);
            Frame frame = new Frame(width, height, pixels);
            if (frame.isValid()) {
                frames.add(frame);
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public boolean hasImage() {
        return !frames.isEmpty();
    }

    public int getFrameCount() {
        return frames.size();
    }

    public Frame getFrame(int index) {
        return index >= 0 && index < frames.size() ? frames.get(index) : null;
    }

    public int getIntervalTicks() {
        return intervalTicks;
    }

    /** 兼容单图调用方：没有画面时返回空帧。 */
    public int getWidth() {
        return frames.isEmpty() ? 0 : frames.get(0).width();
    }

    public int getHeight() {
        return frames.isEmpty() ? 0 : frames.get(0).height();
    }

    public int[] getPixels() {
        return frames.isEmpty() ? EMPTY : frames.get(0).pixels();
    }

    public Direction getFacing() {
        return Direction.from2DDataValue(facing);
    }

    public MediaStyle getStyle() {
        return style;
    }

    public void setStyle(MediaStyle newStyle) {
        this.style = newStyle == null ? MediaStyle.DEFAULT : newStyle;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public long getLastParticleTick() {
        return lastParticleTick;
    }

    public void setLastParticleTick(long tick) {
        this.lastParticleTick = tick;
    }

    public void setImage(int newWidth, int newHeight, int[] newPixels, Direction newFacing, MediaStyle newStyle) {
        List<Frame> single = new ArrayList<>(1);
        Frame frame = new Frame(newWidth, newHeight, newPixels);
        if (frame.isValid()) {
            single.add(frame);
        }
        setAlbum(single, intervalTicks, newFacing, newStyle);
    }

    public void setAlbum(List<Frame> newFrames, int newIntervalTicks, Direction newFacing, MediaStyle newStyle) {
        frames.clear();
        if (newFrames != null) {
            for (Frame frame : newFrames) {
                if (frame != null && frame.isValid() && frames.size() < MAX_FRAMES) {
                    frames.add(new Frame(frame.width(), frame.height(), frame.pixels().clone()));
                }
            }
        }
        intervalTicks = clampInterval(newIntervalTicks);
        facing = newFacing.get2DDataValue();
        style = newStyle == null ? MediaStyle.DEFAULT : newStyle;
        this.lastParticleTick = Long.MIN_VALUE;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    private static int clampInterval(int ticks) {
        return Math.max(MIN_INTERVAL_TICKS, Math.min(MAX_INTERVAL_TICKS, ticks));
    }
}
