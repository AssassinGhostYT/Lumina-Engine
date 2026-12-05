package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * DDS reader for the textures Unity / Unreal export: uncompressed RGB(A) and the common DXT1 / DXT3 / DXT5
 * compressed formats (also inside a DX10 header). Only the first surface / mip level is used.
 */
public final class DdsReader {
    private static final int DDS_MAGIC = 0x20534444;
    private static final int DDPF_FOURCC = 0x4;
    private static final int DDPF_RGB = 0x40;
    private static final int DDPF_LUMINANCE = 0x20000;
    private static final int FOURCC_DXT1 = 0x31545844;
    private static final int FOURCC_DXT3 = 0x33545844;
    private static final int FOURCC_DXT5 = 0x35545844;
    private static final int FOURCC_DX10 = 0x30315844;

    private DdsReader() {
    }

    public static final class Image {
        public final int width;
        public final int height;
        public final int[] pixels;

        Image(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
    }

    public static Image read(byte[] data) {
        if (data == null || data.length < 128) return null;
        try {
            ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if (bb.getInt(0) != DDS_MAGIC) return null;
            int height = bb.getInt(12);
            int width = bb.getInt(16);
            if (width <= 0 || height <= 0) return null;
            int pfFlags = bb.getInt(80);
            int fourCC = bb.getInt(84);
            int bpp = bb.getInt(88);
            int rMask = bb.getInt(92);
            int gMask = bb.getInt(96);
            int bMask = bb.getInt(100);
            int aMask = bb.getInt(104);
            int offset = 128;
            int format = fourCC;
            if (fourCC == FOURCC_DX10) {
                if (data.length < 148) return null;
                int dxgi = bb.getInt(128);
                offset = 148;
                if (dxgi == 71 || dxgi == 72) format = FOURCC_DXT1;
                else if (dxgi == 74 || dxgi == 75) format = FOURCC_DXT3;
                else if (dxgi == 77 || dxgi == 78) format = FOURCC_DXT5;
                else if (dxgi == 87 || dxgi == 91) {
                    format = 0;
                    pfFlags = DDPF_RGB;
                    bpp = 32;
                    rMask = 0x00ff0000;
                    gMask = 0x0000ff00;
                    bMask = 0x000000ff;
                    aMask = 0xff000000;
                } else if (dxgi == 28 || dxgi == 29) {
                    format = 0;
                    pfFlags = DDPF_RGB;
                    bpp = 32;
                    rMask = 0x000000ff;
                    gMask = 0x0000ff00;
                    bMask = 0x00ff0000;
                    aMask = 0xff000000;
                } else return null;
            }
            int[] pixels = new int[width * height];
            if (format == FOURCC_DXT1 || format == FOURCC_DXT3 || format == FOURCC_DXT5) {
                decodeDxt(data, offset, width, height, format, pixels);
            } else if ((pfFlags & DDPF_RGB) != 0 || (pfFlags & DDPF_LUMINANCE) != 0) {
                decodeRaw(data, offset, width, height, bpp, pfFlags, rMask, gMask, bMask, aMask, pixels);
            } else {
                return null;
            }
            return new Image(width, height, pixels);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Pixmap pixmap(byte[] data) {
        Image image = read(data);
        if (image == null) return null;
        Pixmap p = new Pixmap(image.width, image.height, Pixmap.Format.RGBA8888);
        p.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < image.height; y++)
            for (int x = 0; x < image.width; x++)
                p.drawPixel(x, y, image.pixels[y * image.width + x]);
        return p;
    }

    public static Texture texture(FileHandle file) {
        if (file == null || !"dds".equalsIgnoreCase(file.extension())) return null;
        Pixmap p = pixmap(file.readBytes());
        if (p == null) return null;
        Texture t = new Texture(p);
        p.dispose();
        return t;
    }

    private static void decodeDxt(byte[] data, int offset, int width, int height, int format, int[] pixels) {
        boolean dxt1 = format == FOURCC_DXT1;
        boolean dxt5 = format == FOURCC_DXT5;
        int blockBytes = dxt1 ? 8 : 16;
        int bw = (width + 3) / 4;
        int bh = (height + 3) / 4;
        int p = offset;
        for (int by = 0; by < bh; by++) {
            for (int bx = 0; bx < bw; bx++) {
                if (p + blockBytes > data.length) return;
                int a0 = 255;
                int[] alpha = null;
                if (!dxt1) {
                    if (dxt5) alpha = dxt5Alpha(data, p);
                    else {
                        alpha = new int[16];
                        for (int i = 0; i < 16; i++)
                            alpha[i] = ((data[p + (i >> 1)] >> ((i & 1) * 4)) & 0x0f) * 17;
                    }
                }
                int cOff = p + (dxt1 ? 0 : 8);
                int c0 = u16(data, cOff);
                int c1 = u16(data, cOff + 2);
                int[] colors = new int[4];
                colors[0] = rgb565(c0);
                colors[1] = rgb565(c1);
                boolean four = !dxt1 || c0 > c1;
                if (four) {
                    colors[2] = mix(colors[0], colors[1], 1, 1, 2);
                    colors[3] = mix(colors[0], colors[1], 1, 3, 4);
                } else {
                    colors[2] = mix(colors[0], colors[1], 1, 1, 2);
                    colors[3] = 0;
                }
                int bits = u32(data, cOff + 4);
                for (int i = 0; i < 16; i++) {
                    int x = bx * 4 + (i & 3);
                    int y = by * 4 + (i >> 2);
                    if (x >= width || y >= height) continue;
                    int idx = (bits >>> (i * 2)) & 3;
                    int color = colors[idx];
                    int a = dxt1 ? (idx == 3 && !four ? 0 : 255) : alpha[i];
                    if (a != 255) color = (color & 0xffffff00) | a;
                    pixels[y * width + x] = color;
                }
                p += blockBytes;
            }
        }
    }

    private static int[] dxt5Alpha(byte[] data, int offset) {
        int a0 = data[offset] & 0xff;
        int a1 = data[offset + 1] & 0xff;
        int[] values = new int[8];
        values[0] = a0;
        values[1] = a1;
        if (a0 > a1) {
            for (int i = 1; i <= 6; i++) values[1 + i] = ((7 - i) * a0 + i * a1) / 7;
        } else {
            for (int i = 1; i <= 4; i++) values[1 + i] = ((5 - i) * a0 + i * a1) / 5;
            values[6] = 0;
            values[7] = 255;
        }
        long bits = 0;
        for (int i = 0; i < 6; i++) bits |= ((long) (data[offset + 2 + i] & 0xff)) << (8 * i);
        int[] out = new int[16];
        for (int i = 0; i < 16; i++) out[i] = values[(int) ((bits >>> (i * 3)) & 7)];
        return out;
    }

    private static void decodeRaw(byte[] data, int offset, int width, int height, int bpp, int flags,
                                  int rMask, int gMask, int bMask, int aMask, int[] pixels) {
        int bytes = (bpp + 7) / 8;
        if (bytes <= 0 || bytes > 4) return;
        int total = width * height;
        for (int i = 0; i < total; i++) {
            int p = offset + i * bytes;
            if (p + bytes > data.length) return;
            int value = 0;
            for (int j = 0; j < bytes; j++) value |= (data[p + j] & 0xff) << (8 * j);
            int r, g, b, a;
            if ((flags & DDPF_LUMINANCE) != 0) {
                r = g = b = expandMask(value, rMask == 0 ? 0xff : rMask);
                a = aMask == 0 ? 255 : expandMask(value, aMask);
            } else {
                r = expandMask(value, rMask);
                g = expandMask(value, gMask);
                b = expandMask(value, bMask);
                a = aMask == 0 ? 255 : expandMask(value, aMask);
            }
            pixels[i] = r << 24 | g << 16 | b << 8 | a;
        }
    }

    private static int expandMask(int value, int mask) {
        if (mask == 0) return 0;
        int shift = Integer.numberOfTrailingZeros(mask);
        int max = mask >>> shift;
        int v = (value & mask) >>> shift;
        return max == 0 ? 0 : v * 255 / max;
    }

    private static int rgb565(int c) {
        int r = ((c >> 11) & 0x1f) * 255 / 31;
        int g = ((c >> 5) & 0x3f) * 255 / 63;
        int b = (c & 0x1f) * 255 / 31;
        return r << 24 | g << 16 | b << 8 | 255;
    }

    private static int mix(int a, int b, int wa, int wb, int total) {
        int r = (((a >> 24) & 0xff) * wa + ((b >> 24) & 0xff) * wb) / total;
        int g = (((a >> 16) & 0xff) * wa + ((b >> 16) & 0xff) * wb) / total;
        int bl = (((a >> 8) & 0xff) * wa + ((b >> 8) & 0xff) * wb) / total;
        return r << 24 | g << 16 | bl << 8 | 255;
    }

    private static int u16(byte[] d, int p) {
        return (d[p] & 0xff) | ((d[p + 1] & 0xff) << 8);
    }

    private static int u32(byte[] d, int p) {
        return (d[p] & 0xff) | ((d[p + 1] & 0xff) << 8) | ((d[p + 2] & 0xff) << 16) | ((d[p + 3] & 0xff) << 24);
    }
}
