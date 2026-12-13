package com.photoparticles.client.video;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.jcodec.api.awt.AWTFrameGrab;
import org.jcodec.containers.mp4.demuxer.MP4Demuxer;
import org.jcodec.containers.mp4.demuxer.MP4DemuxerTrack;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;

/**
 * 把 GIF 或 MP4 解析成固定帧率、固定尺寸的帧序列，再打包成可传输的数据。
 * 解析可能很慢，调用方必须放在后台线程。
 */
public final class VideoTranscoder {
    public static final int MAX_SIDE = 192;
    public static final int MAX_FRAMES = 40;
    public static final int MIN_FRAMES = 8;
    /** 打包后允许上传的最大字节数。 */
    public static final int MAX_BLOB_BYTES = 8 * 1024 * 1024;
    public static final int MAX_AUDIO_BYTES = 2 * 1024 * 1024;
    /** 音轨统一转成这个采样率，够用又省体积。 */
    private static final int AUDIO_RATE = 11025;
    /** 视频固定 10 fps 播放，音轨也按这个时长对齐。 */
    private static final double DISPLAY_FPS = 10.0;

    public interface Progress {
        void update(float fraction, String text);
    }

    public record Result(byte[] video, byte[] audio) {
    }

    private record Frames(List<int[]> frames, int width, int height) {
    }

    private record Packed(byte[] blob, int frameCount) {
    }

    private VideoTranscoder() {
    }

    public static boolean isVideoFile(File file) {
        return file.getName().toLowerCase(Locale.ROOT).endsWith(".mp4");
    }

    /**
     * 返回打包好的视频数据（和可选的音轨），体积过大时自动抽帧和降尺寸；完全无法解析时返回 null。
     */
    public static Result transcode(File file, Progress progress) throws Exception {
        int[][] steps = {
                {MAX_SIDE, MAX_FRAMES},
                {160, 24},
                {128, 16},
                {96, 12}
        };
        Packed packed = null;
        for (int[] step : steps) {
            packed = build(file, step[0], step[1], progress);
            if (packed == null) {
                throw new IllegalStateException("解析失败，可能不是标准 GIF/MP4 文件");
            }
            com.photoparticles.PhotoParticlesMod.LOGGER.info("video transcode: {} {}px {} frames -> {} bytes",
                    file.getName(), step[0], step[1], packed.blob().length);
            if (packed.blob().length <= MAX_BLOB_BYTES) {
                break;
            }
            progress.update(0.0F, "体积过大，降低画质重试");
        }
        if (packed == null || packed.blob().length > MAX_BLOB_BYTES) {
            throw new IllegalStateException("视频太大，剪短一点再试");
        }
        byte[] audio = null;
        try {
            progress.update(0.9F, "解析音轨");
            audio = decodeAudio(file, packed.frameCount(), progress);
        } catch (Throwable e) {
            com.photoparticles.PhotoParticlesMod.LOGGER.warn("audio decode failed: " + file, e);
        }
        return new Result(packed.blob(), audio);
    }

    private static Packed build(File file, int maxSide, int maxFrames, Progress progress) throws Exception {
        Frames decoded = isVideoFile(file)
                ? decodeVideo(file, maxSide, maxFrames, progress)
                : decodeGif(file, maxSide, maxFrames, progress);
        if (decoded.frames.isEmpty()) {
            return null;
        }
        return new Packed(VideoBlob.pack(decoded.width, decoded.height, decoded.frames), decoded.frames.size());
    }

    private static Frames decodeGif(File file, int maxSide, int maxFrames, Progress progress) {
        List<int[]> frames = new ArrayList<>();
        int width = 0;
        int height = 0;
        try (ImageInputStream stream = ImageIO.createImageInputStream(file)) {
            if (stream == null) {
                throw new IllegalStateException("文件读不出来");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IllegalStateException("没有可用的图片解码器");
            }
            ImageReader reader = readers.next();
            reader.setInput(stream, false, false);
            int count = Math.min(reader.getNumImages(true), maxFrames);
            if (count <= 0) {
                throw new IllegalStateException("文件里没有帧");
            }
            for (int i = 0; i < count; i++) {
                BufferedImage frame = reader.read(i);
                if (frame == null) {
                    continue;
                }
                if (width == 0) {
                    double scale = Math.min(1.0D, (double) maxSide / Math.max(frame.getWidth(), frame.getHeight()));
                    width = Math.max(1, (int) Math.round(frame.getWidth() * scale));
                    height = Math.max(1, (int) Math.round(frame.getHeight() * scale));
                }
                frames.add(resize(frame, width, height));
                progress.update((i + 1) / (float) count, "解析 GIF " + (i + 1) + "/" + count);
            }
            reader.dispose();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Throwable e) {
            com.photoparticles.PhotoParticlesMod.LOGGER.error("gif decode failed: " + file, e);
            throw new IllegalStateException("GIF 解码异常：" + e.getClass().getSimpleName(), e);
        }
        if (frames.isEmpty()) {
            throw new IllegalStateException("GIF 里没有可用画面");
        }
        return new Frames(frames, width, height);
    }

    private static Frames decodeVideo(File file, int maxSide, int maxFrames, Progress progress) throws Exception {
        List<int[]> frames = new ArrayList<>();
        int width = 0;
        int height = 0;
        try (SeekableByteChannel channel = NIOUtils.readableChannel(file)) {
            AWTFrameGrab grab = AWTFrameGrab.createAWTFrameGrab(channel);
            int total = Math.max(1, grab.getVideoTrack().getMeta().getTotalFrames());
            int step = Math.max(1, total / Math.max(1, maxFrames));
            for (int index = 0; index < total && frames.size() < maxFrames; index++) {
                BufferedImage image = grab.getFrame();
                if (image == null) {
                    continue;
                }
                if (width == 0) {
                    double scale = Math.min(1.0D, (double) maxSide / Math.max(image.getWidth(), image.getHeight()));
                    width = Math.max(1, (int) Math.round(image.getWidth() * scale));
                    height = Math.max(1, (int) Math.round(image.getHeight() * scale));
                }
                if (index % step == 0) {
                    frames.add(resize(image, width, height));
                    progress.update(Math.min(0.98F, index / (float) total),
                            "解析视频 " + frames.size() + "/" + maxFrames);
                }
            }
        }
        return new Frames(frames, width, height);
    }

    /**
     * 抽出 MP4 的 AAC 音轨，混成单声道并按视频显示时长重采样，
     * 这样画面和声音的时间轴对得上。没有音轨或解码失败时返回 null。
     */
    private static byte[] decodeAudio(File file, int frameCount, Progress progress) throws Exception {
        if (!isVideoFile(file)) {
            return null;
        }
        short[] mono;
        int sourceRate;
        try (SeekableByteChannel channel = NIOUtils.readableChannel(file)) {
            MP4Demuxer demuxer = MP4Demuxer.createMP4Demuxer(channel);
            try {
                if (demuxer.getAudioTracks().isEmpty()) {
                    return null;
                }
                MP4DemuxerTrack track = (MP4DemuxerTrack) demuxer.getAudioTracks().get(0);
                if (!"mp4a".equals(track.getFourcc())) {
                    return null;
                }
                java.nio.ByteBuffer privateData = org.jcodec.codecs.aac.AACUtils
                        .getCodecPrivate(track.getSampleEntries()[0]);
                if (privateData == null || !privateData.hasRemaining()) {
                    return null;
                }
                byte[] config = new byte[privateData.remaining()];
                privateData.get(config);
                net.sourceforge.jaad.aac.Decoder decoder = new net.sourceforge.jaad.aac.Decoder(config);
                net.sourceforge.jaad.aac.SampleBuffer sampleBuffer = new net.sourceforge.jaad.aac.SampleBuffer();

                java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
                sourceRate = 0;
                int channels = 1;
                boolean bigEndian = true;
                int packets = 0;
                long maxBytes = 60L * 192000L * 2L;
                while (raw.size() < maxBytes) {
                    java.nio.ByteBuffer packetBuffer = java.nio.ByteBuffer.allocate(1 << 16);
                    org.jcodec.containers.mp4.MP4Packet packet = track.getNextFrame(packetBuffer);
                    if (packet == null) {
                        break;
                    }
                    byte[] frame = new byte[packet.getData().remaining()];
                    packet.getData().get(frame);
                    decoder.decodeFrame(frame, sampleBuffer);
                    byte[] pcm = sampleBuffer.getData();
                    if (pcm == null || pcm.length == 0) {
                        continue;
                    }
                    if (sourceRate == 0) {
                        sourceRate = sampleBuffer.getSampleRate();
                        channels = Math.max(1, sampleBuffer.getChannels());
                        bigEndian = sampleBuffer.isBigEndian();
                    }
                    raw.write(pcm);
                    packets++;
                    progress.update(0.9F + Math.min(0.08F, packets / 400.0F), "解析音轨");
                }
                if (sourceRate <= 0 || raw.size() < 2) {
                    return null;
                }
                mono = toMono(raw.toByteArray(), channels, bigEndian);
            } finally {
                demuxer.close();
            }
        }
        if (mono.length == 0) {
            return null;
        }
        int targetRate = Math.min(AUDIO_RATE, sourceRate);
        int targetCount = (int) Math.round(frameCount / DISPLAY_FPS * targetRate);
        targetCount = Math.max(1, Math.min(60 * targetRate, targetCount));
        byte[] pcm = new byte[targetCount * 2];
        for (int i = 0; i < targetCount; i++) {
            double position = (double) i * mono.length / targetCount;
            int index = Math.min(mono.length - 1, (int) position);
            int next = Math.min(mono.length - 1, index + 1);
            double fraction = position - index;
            int sample = (int) Math.round(mono[index] * (1.0D - fraction) + mono[next] * fraction);
            sample = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sample));
            pcm[i * 2] = (byte) (sample & 0xFF);
            pcm[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
        }
        byte[] blob = AudioBlob.pack(targetRate, targetCount, pcm);
        if (blob.length > MAX_AUDIO_BYTES) {
            com.photoparticles.PhotoParticlesMod.LOGGER.warn("audio dropped, blob too large: {} bytes", blob.length);
            return null;
        }
        com.photoparticles.PhotoParticlesMod.LOGGER.info("audio transcoded: {} Hz {} samples -> {} bytes",
                targetRate, targetCount, blob.length);
        return blob;
    }

    private static short[] toMono(byte[] raw, int channels, boolean bigEndian) {
        int frames = raw.length / (2 * channels);
        short[] mono = new short[frames];
        for (int i = 0; i < frames; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                int offset = (i * channels + c) * 2;
                int low = raw[offset] & 0xFF;
                int high = raw[offset + 1] & 0xFF;
                int value = bigEndian ? (high << 8) | low : (low << 8) | high;
                sum += (short) value;
            }
            mono[i] = (short) (sum / channels);
        }
        return mono;
    }

    private static int[] resize(BufferedImage source, int width, int height) {
        int[] pixels = new int[width * height];
        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        int[] row = new int[sourceWidth];
        for (int y = 0; y < height; y++) {
            int y0 = (int) ((long) y * sourceHeight / height);
            int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * sourceHeight / height));
            for (int x = 0; x < width; x++) {
                int x0 = (int) ((long) x * sourceWidth / width);
                int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * sourceWidth / width));
                pixels[y * width + x] = average(source, x0, y0, x1, y1, row);
            }
        }
        return pixels;
    }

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
}
