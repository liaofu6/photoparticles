package com.photoparticles.client.video;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * 视频音轨的打包格式：头信息 + Deflate 压缩的 16 位单声道 PCM。
 * 采样数据在客户端之间直接传这一份，不用再解码 AAC。
 */
public final class AudioBlob {
    private static final int MAGIC = 0x50504146; // "PPAF"
    private static final int FORMAT = 1;

    public record Decoded(int sampleRate, int sampleCount, byte[] pcm) {
    }

    private AudioBlob() {
    }

    public static boolean isBlob(byte[] data) {
        if (data == null || data.length < 16) {
            return false;
        }
        return (data[0] & 0xFF) == ((MAGIC >>> 24) & 0xFF)
                && (data[1] & 0xFF) == ((MAGIC >>> 16) & 0xFF)
                && (data[2] & 0xFF) == ((MAGIC >>> 8) & 0xFF)
                && (data[3] & 0xFF) == (MAGIC & 0xFF);
    }

    public static byte[] pack(int sampleRate, int sampleCount, byte[] pcm) throws Exception {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream(Math.max(1024, pcm.length / 2));
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DeflaterOutputStream out = new DeflaterOutputStream(compressed, deflater)) {
            out.write(pcm);
        } finally {
            deflater.end();
        }
        ByteArrayOutputStream header = new ByteArrayOutputStream(32);
        DataOutputStream head = new DataOutputStream(header);
        head.writeInt(MAGIC);
        head.writeByte(FORMAT);
        head.writeInt(sampleRate);
        head.writeInt(sampleCount);
        head.writeInt(compressed.size());
        head.flush();
        byte[] headBytes = header.toByteArray();
        byte[] body = compressed.toByteArray();
        byte[] result = new byte[headBytes.length + body.length];
        System.arraycopy(headBytes, 0, result, 0, headBytes.length);
        System.arraycopy(body, 0, result, headBytes.length, body.length);
        return result;
    }

    public static Decoded unpack(byte[] data) throws Exception {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readInt() != MAGIC || in.readByte() != FORMAT) {
            return null;
        }
        int sampleRate = in.readInt();
        int sampleCount = in.readInt();
        int compressedLength = in.readInt();
        if (sampleRate <= 0 || sampleCount <= 0 || compressedLength <= 0) {
            return null;
        }
        byte[] compressed = in.readNBytes(compressedLength);
        ByteArrayOutputStream plain = new ByteArrayOutputStream(sampleCount * 2);
        try (InflaterInputStream iis = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            iis.transferTo(plain);
        }
        byte[] pcm = plain.toByteArray();
        if (pcm.length != sampleCount * 2) {
            return null;
        }
        return new Decoded(sampleRate, sampleCount, pcm);
    }
}
