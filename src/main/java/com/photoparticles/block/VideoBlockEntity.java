package com.photoparticles.block;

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

public class VideoBlockEntity extends BlockEntity {
    private static final int MAX_PATH_LENGTH = 512;
    private static final int[] EMPTY_INTS = new int[0];
    private static final byte[] EMPTY_DATA = new byte[0];

    private String source = "";
    private byte[] data = EMPTY_DATA;
    private byte[] audio = EMPTY_DATA;
    private int dataVersion;
    private int facing = Direction.SOUTH.get2DDataValue();
    private MediaStyle style = MediaStyle.DEFAULT;
    /** 播放速度百分比，100 表示原始速度。 */
    private int speedPercent = 100;
    private boolean looping = true;
    private boolean paused = false;
    /** 锚点位置（单位：帧），配合锚点时间推算当前帧。 */
    private double anchorPos;
    private long anchorTick;

    public VideoBlockEntity(BlockPos pos, BlockState state) {
        super(PhotoBlockEntities.VIDEO_BLOCK_ENTITY, pos, state);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("Source", source);
        output.putInt("Facing", facing);
        output.putInt("DataVersion", dataVersion);
        output.putInt("DataLength", data.length);
        output.putIntArray("Data", pack(data));
        output.putInt("AudioLength", audio.length);
        output.putIntArray("Audio", pack(audio));
        style.write(output);
        output.putInt("SpeedPercent", speedPercent);
        output.putBoolean("Looping", looping);
        output.putBoolean("Paused", paused);
        output.putDouble("AnchorPos", anchorPos);
        output.putLong("AnchorTick", anchorTick);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        source = input.getStringOr("Source", "");
        facing = input.getIntOr("Facing", Direction.SOUTH.get2DDataValue()) & 3;
        dataVersion = input.getIntOr("DataVersion", 0);
        data = unpack(input.getIntArray("Data").orElse(EMPTY_INTS), input.getIntOr("DataLength", 0));
        audio = unpack(input.getIntArray("Audio").orElse(EMPTY_INTS), input.getIntOr("AudioLength", 0));
        style = MediaStyle.read(input);
        speedPercent = clampSpeed(input.getIntOr("SpeedPercent", 100));
        looping = input.getBooleanOr("Looping", true);
        paused = input.getBooleanOr("Paused", false);
        anchorPos = input.getDoubleOr("AnchorPos", 0.0D);
        anchorTick = input.getLongOr("AnchorTick", 0L);
    }

    /**
     * 同步包只带元信息，GIF 本体由客户端按需单独请求，
     * 避免几 MB 的数据跟着方块更新包反复发送。
     */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.remove("Data");
        tag.remove("Audio");
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public String getSource() {
        return source;
    }

    public byte[] getData() {
        return data;
    }

    public byte[] getAudio() {
        return audio;
    }

    public boolean hasAudio() {
        return audio.length > 0;
    }

    public int getDataVersion() {
        return dataVersion;
    }

    public boolean hasData() {
        return data.length > 0;
    }

    public Direction getFacing() {
        return Direction.from2DDataValue(facing & 3);
    }

    public MediaStyle getStyle() {
        return style;
    }

    public int getSpeedPercent() {
        return speedPercent;
    }

    public boolean isLooping() {
        return looping;
    }

    public boolean isPaused() {
        return paused;
    }

    public double getAnchorPos() {
        return anchorPos;
    }

    public long getAnchorTick() {
        return anchorTick;
    }

    /** 当前播放到第几帧（小数），暂停时停在锚点。 */
    public double playhead(long nowTick) {
        if (paused) {
            return anchorPos;
        }
        return anchorPos + (nowTick - anchorTick) * speedPercent / 200.0D;
    }

    /** 修改播放参数前先把位置换算成锚点，避免变速、暂停时画面跳帧。 */
    public void applyControl(int newSpeedPercent, boolean newLooping, boolean newPaused, boolean restart) {
        long now = this.level != null ? this.level.getGameTime() : 0L;
        double position = restart ? 0.0D : playhead(now);
        this.anchorPos = Math.max(0.0D, position);
        this.anchorTick = now;
        this.speedPercent = clampSpeed(newSpeedPercent);
        this.looping = newLooping;
        this.paused = newPaused;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setStyle(MediaStyle newStyle) {
        this.style = newStyle == null ? MediaStyle.DEFAULT : newStyle;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void setSource(String path, Direction direction, byte[] videoData, byte[] audioData) {
        if (path == null) {
            path = "";
        }
        this.source = path.length() > MAX_PATH_LENGTH ? path.substring(0, MAX_PATH_LENGTH) : path;
        this.data = videoData == null ? EMPTY_DATA : videoData.clone();
        this.audio = audioData == null ? EMPTY_DATA : audioData.clone();
        this.dataVersion = level != null && level.getRandom() != null
                ? level.getRandom().nextInt()
                : (int) System.nanoTime();
        this.facing = direction.get2DDataValue();
        this.anchorPos = 0.0D;
        this.anchorTick = this.level != null ? this.level.getGameTime() : 0L;
        this.paused = false;
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    private static int[] pack(byte[] bytes) {
        int[] ints = new int[(bytes.length + 3) / 4];
        for (int i = 0; i < bytes.length; i++) {
            ints[i >> 2] |= (bytes[i] & 0xFF) << ((i & 3) * 8);
        }
        return ints;
    }

    private static int clampSpeed(int percent) {
        return Math.max(25, Math.min(400, percent));
    }

    private static byte[] unpack(int[] ints, int length) {
        if (length <= 0 || length > ints.length * 4) {
            return EMPTY_DATA;
        }
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (ints[i >> 2] >>> ((i & 3) * 8));
        }
        return bytes;
    }
}
