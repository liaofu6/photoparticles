package com.photoparticles.client.audio;

import com.photoparticles.block.VideoBlockEntity;
import com.photoparticles.client.VideoDataCache;
import com.photoparticles.client.video.AudioBlob;
import java.util.HashMap;
import java.util.Map;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 视频方块的音轨播放。声音由每个客户端本地播放并按距离衰减，
 * 播放位置跟随方块的播放头，暂停或超出距离就停下。
 */
public final class VideoAudioPlayer {
    private static final int MAX_DISTANCE = 32;
    private static final double DISPLAY_FPS = 10.0D;
    private static final long RESYNC_INTERVAL_MS = 2000L;

    private static final Map<BlockPos, Track> TRACKS = new HashMap<>();
    private static int tickCounter;
    private static boolean available = true;

    private VideoAudioPlayer() {
    }

    public static void track(BlockPos pos) {
        if (available) {
            TRACKS.computeIfAbsent(pos, key -> new Track());
        }
    }

    public static void untrackChunk(LevelChunk chunk) {
        for (BlockPos pos : chunk.getBlockEntities().keySet()) {
            Track track = TRACKS.remove(pos);
            if (track != null) {
                track.close();
            }
        }
    }

    public static void clearAll() {
        for (Track track : TRACKS.values()) {
            track.close();
        }
        TRACKS.clear();
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null || !available) {
            clearAll();
            return;
        }
        if (++tickCounter % 5 != 0) {
            return;
        }
        TRACKS.entrySet().removeIf(entry -> {
            BlockPos pos = entry.getKey();
            Track track = entry.getValue();
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (!(blockEntity instanceof VideoBlockEntity video)) {
                track.close();
                return true;
            }
            double distanceSqr = minecraft.player.distanceToSqr(
                    pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (distanceSqr > (double) MAX_DISTANCE * MAX_DISTANCE || video.isPaused()) {
                track.silence();
                return false;
            }
            VideoDataCache.Entry data = VideoDataCache.get(pos);
            if (data == null || data.version() != video.getDataVersion()) {
                track.silence();
                VideoDataCache.request(pos);
                return false;
            }
            if (data.audio().length == 0) {
                // 这个视频本身没有音轨，不用反复索要
                track.silence();
                return false;
            }
            track.play(level, video, data.audio(), Math.sqrt(distanceSqr));
            return false;
        });
    }

    private static final class Track {
        private Clip clip;
        private byte[] decodedFrom;
        private AudioBlob.Decoded decoded;
        private boolean failed;
        private long lastSync;
        private float lastRate = 1.0F;

        private void play(ClientLevel level, VideoBlockEntity video, byte[] blob, double distance) {
            if (failed) {
                return;
            }
            try {
                if (decoded == null || decodedFrom != blob) {
                    decoded = AudioBlob.unpack(blob);
                    decodedFrom = blob;
                    closeClip();
                    if (decoded == null || decoded.sampleCount() <= 0) {
                        failed = true;
                        return;
                    }
                }
                if (clip == null) {
                    clip = open(decoded);
                    if (clip == null) {
                        failed = true;
                        return;
                    }
                    lastSync = 0L;
                }
                double duration = (double) decoded.sampleCount() / decoded.sampleRate();
                double seconds = video.playhead(level.getGameTime()) / DISPLAY_FPS;
                if (!video.isLooping() && seconds >= duration) {
                    clip.stop();
                    return;
                }
                double position = video.isLooping() && duration > 0.0D
                        ? seconds % duration
                        : Math.min(seconds, Math.max(0.0D, duration - 0.05D));
                long now = System.currentTimeMillis();
                if (!clip.isRunning()) {
                    clip.setMicrosecondPosition((long) (position * 1_000_000.0D));
                    clip.loop(video.isLooping() ? Clip.LOOP_CONTINUOUSLY : 0);
                    clip.start();
                    lastSync = now;
                } else if (now - lastSync > RESYNC_INTERVAL_MS) {
                    lastSync = now;
                    double current = clip.getMicrosecondPosition() / 1_000_000.0D;
                    if (Math.abs(current - position) > 0.35D) {
                        clip.setMicrosecondPosition((long) (position * 1_000_000.0D));
                    }
                }
                applySpeed(video.getSpeedPercent());
                applyVolume(distance);
            } catch (Throwable e) {
                failed = true;
                closeClip();
                com.photoparticles.PhotoParticlesMod.LOGGER.warn("video audio playback failed", e);
            }
        }

        private Clip open(AudioBlob.Decoded data) {
            try {
                AudioFormat format = new AudioFormat(data.sampleRate(), 16, 1, true, false);
                Clip newClip = AudioSystem.getClip();
                newClip.open(format, data.pcm(), 0, data.pcm().length);
                return newClip;
            } catch (Throwable e) {
                com.photoparticles.PhotoParticlesMod.LOGGER.warn("no audio output available: {}", e.toString());
                available = false;
                return null;
            }
        }

        private void applySpeed(int speedPercent) {
            if (clip == null) {
                return;
            }
            float rate = Math.max(0.25F, Math.min(4.0F, speedPercent / 100.0F));
            if (Math.abs(rate - lastRate) < 0.01F) {
                return;
            }
            lastRate = rate;
            try {
                if (clip.isControlSupported(FloatControl.Type.SAMPLE_RATE)) {
                    ((FloatControl) clip.getControl(FloatControl.Type.SAMPLE_RATE)).setValue(rate * decoded.sampleRate());
                }
            } catch (Throwable ignored) {
                // 部分混音器不支持改速，保持原速播放
            }
        }

        private void applyVolume(double distance) {
            if (clip == null) {
                return;
            }
            double fade = Math.max(0.0D, 1.0D - distance / MAX_DISTANCE);
            double volume = fade * fade * 0.7D;
            try {
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    float gain = volume <= 0.001D ? -80.0F : (float) (20.0D * Math.log10(volume));
                    ((FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN)).setValue(gain);
                }
            } catch (Throwable ignored) {
                // 没有音量控制就按原始音量播放
            }
        }

        private void silence() {
            try {
                if (clip != null && clip.isRunning()) {
                    clip.stop();
                }
            } catch (Throwable ignored) {
            }
        }

        private void closeClip() {
            if (clip != null) {
                try {
                    clip.stop();
                    clip.close();
                } catch (Throwable ignored) {
                }
                clip = null;
            }
        }

        private void close() {
            closeClip();
            decoded = null;
            decodedFrom = null;
        }
    }
}
