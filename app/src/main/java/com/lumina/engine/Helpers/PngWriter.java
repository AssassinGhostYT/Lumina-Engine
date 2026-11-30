package com.lumina.engine.Helpers;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/** Small RGBA8888 PNG encoder used when a Unity material texture needs to be embedded in a GLB. */
public final class PngWriter {
    private PngWriter() {
    }

    public static byte[] rgba(int width, int height, int[] pixels) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream ih = new DataOutputStream(ihdr);
        ih.writeInt(width);
        ih.writeInt(height);
        ih.writeByte(8);
        ih.writeByte(6);
        ih.writeByte(0);
        ih.writeByte(0);
        ih.writeByte(0);
        chunk(data, "IHDR", ihdr.toByteArray());

        ByteArrayOutputStream raw = new ByteArrayOutputStream((width * 4 + 1) * height);
        for (int y = 0; y < height; y++) {
            raw.write(0);
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int p = pixels[row + x];
                raw.write(p >>> 24);
                raw.write(p >>> 16);
                raw.write(p >>> 8);
                raw.write(p);
            }
        }
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        DeflaterOutputStream deflater = new DeflaterOutputStream(compressed);
        deflater.write(raw.toByteArray());
        deflater.close();
        chunk(data, "IDAT", compressed.toByteArray());
        chunk(data, "IEND", new byte[0]);
        data.flush();
        return out.toByteArray();
    }

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt((int) crc.getValue());
    }
}
