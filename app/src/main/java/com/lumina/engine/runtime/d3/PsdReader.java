package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

/**
 * PSD reader for the composite image Unity / Unreal textures usually store: 8/16-bit RGB, RGBA or grayscale,
 * uncompressed or PackBits RLE. Layer data is skipped; the flattened composite is the texture.
 */
public final class PsdReader {
    private PsdReader() {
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
        if (data == null || data.length < 26) return null;
        try {
            if (data[0] != '8' || data[1] != 'B' || data[2] != 'P' || data[3] != 'S') return null;
            if (u16(data, 4) != 1) return null;
            int channels = u16(data, 12);
            int height = s32(data, 14);
            int width = s32(data, 18);
            int depth = u16(data, 22);
            int mode = u16(data, 24);
            if (channels <= 0 || channels > 16 || width <= 0 || height <= 0) return null;
            if (depth != 8 && depth != 16) return null;
            if (!(mode == 1 || mode == 3 || mode == 4)) return null;

            int pos = 26;
            pos = skipSection(data, pos); // color mode data
            pos = skipSection(data, pos); // image resources
            pos = skipSection(data, pos); // layer and mask information
            if (pos < 0 || pos + 2 > data.length) return null;
            int compression = u16(data, pos);
            pos += 2;

            byte[][] planes = new byte[channels][];
            int count = width * height;
            for (int c = 0; c < channels; c++) planes[c] = new byte[count];

            if (compression == 0) {
                int bytes = depth == 16 ? 2 : 1;
                if (pos + (long) count * channels * bytes > data.length) return null;
                for (int c = 0; c < channels; c++) {
                    for (int i = 0; i < count; i++) {
                        planes[c][i] = data[pos];
                        pos += bytes;
                    }
                }
            } else if (compression == 1) {
                int rows = channels * height;
                if (pos + rows * 2 > data.length) return null;
                int[] rowBytes = new int[rows];
                for (int i = 0; i < rows; i++) {
                    rowBytes[i] = u16(data, pos);
                    pos += 2;
                }
                int rowLen = width * (depth == 16 ? 2 : 1);
                byte[] row = new byte[rowLen];
                for (int c = 0; c < channels; c++) {
                    for (int y = 0; y < height; y++) {
                        int n = rowBytes[c * height + y];
                        if (pos + n > data.length) return null;
                        int end = decodePackBits(data, pos, n, row, rowLen);
                        if (end < 0) return null;
                        pos += n;
                        if (depth == 8) {
                            System.arraycopy(row, 0, planes[c], y * width, Math.min(width, rowLen));
                        } else {
                            for (int x = 0; x < width; x++) planes[c][y * width + x] = row[x * 2];
                        }
                    }
                }
            } else {
                return null;
            }

            int[] pixels = new int[count];
            for (int i = 0; i < count; i++) {
                int r, g, b, a = 255;
                if (mode == 3) {
                    if (channels < 3) return null;
                    r = planes[0][i] & 0xff;
                    g = planes[1][i] & 0xff;
                    b = planes[2][i] & 0xff;
                    if (channels >= 4) a = planes[3][i] & 0xff;
                } else if (mode == 1) {
                    r = g = b = planes[0][i] & 0xff;
                    if (channels >= 2) a = planes[1][i] & 0xff;
                } else {
                    if (channels < 4) return null;
                    int c = planes[0][i] & 0xff;
                    int m = planes[1][i] & 0xff;
                    int y = planes[2][i] & 0xff;
                    int k = planes[3][i] & 0xff;
                    r = (255 - c) * (255 - k) / 255;
                    g = (255 - m) * (255 - k) / 255;
                    b = (255 - y) * (255 - k) / 255;
                }
                pixels[i] = r << 24 | g << 16 | b << 8 | a;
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
        if (file == null || !"psd".equalsIgnoreCase(file.extension())) return null;
        Pixmap p = pixmap(file.readBytes());
        if (p == null) return null;
        Texture t = new Texture(p);
        p.dispose();
        return t;
    }

    private static int skipSection(byte[] data, int pos) {
        if (pos < 0 || pos + 4 > data.length) return -1;
        int len = s32(data, pos);
        if (len < 0 || pos + 4 + len > data.length) return -1;
        return pos + 4 + len;
    }

    /** Decodes one PackBits row; returns the input position after the row, or -1 on malformed data. */
    private static int decodePackBits(byte[] data, int pos, int len, byte[] out, int outLen) {
        int end = pos + len;
        int o = 0;
        while (o < outLen && pos < end) {
            int n = data[pos++] & 0xff;
            if (n < 128) {
                int copy = n + 1;
                if (pos + copy > end) return -1;
                int take = Math.min(copy, outLen - o);
                System.arraycopy(data, pos, out, o, take);
                pos += copy;
                o += take;
            } else if (n > 128) {
                int copy = 257 - n;
                if (pos >= end) return -1;
                int v = data[pos++] & 0xff;
                int take = Math.min(copy, outLen - o);
                for (int i = 0; i < take; i++) out[o++] = (byte) v;
            }
        }
        return pos;
    }

    private static int u16(byte[] d, int p) {
        return ((d[p] & 0xff) << 8) | (d[p + 1] & 0xff);
    }

    private static int s32(byte[] d, int p) {
        return ((d[p] & 0xff) << 24) | ((d[p + 1] & 0xff) << 16) | ((d[p + 2] & 0xff) << 8) | (d[p + 3] & 0xff);
    }
}
