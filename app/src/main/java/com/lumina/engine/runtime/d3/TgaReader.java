package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;

/**
 * Minimal TGA reader for the textures exported by Unity and Unreal (24/32-bit true color, 8-bit grayscale,
 * color-mapped and their RLE variants). libGDX's Pixmap does not decode TGA, so the importer reads it first and
 * hands a normal Pixmap to the texture cache.
 */
public final class TgaReader {
    private TgaReader() {
    }

    /** Decoded image: pixels are packed RGBA8888 (the same layout as {@link Pixmap.Format#RGBA8888}). */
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

    /** Returns null when the file is not a supported TGA. */
    public static Image read(byte[] data) {
        if (data == null || data.length < 18) return null;
        try {
            int idLength = data[0] & 0xff;
            int colorMapType = data[1] & 0xff;
            int imageType = data[2] & 0xff;
            int cmapFirst = u16(data, 3);
            int cmapLength = u16(data, 5);
            int cmapDepth = data[7] & 0xff;
            int width = u16(data, 12);
            int height = u16(data, 14);
            int bpp = data[16] & 0xff;
            int descriptor = data[17] & 0xff;
            if (width <= 0 || height <= 0) return null;
            boolean rle = imageType == 9 || imageType == 10 || imageType == 11;
            int baseType = imageType - (rle ? 8 : 0);
            if (baseType < 1 || baseType > 3) return null;

            int pos = 18 + idLength;
            if (pos > data.length) return null;

            int[] palette = null;
            if (colorMapType == 1) {
                if (cmapLength <= 0 || cmapDepth == 0) return null;
                int entryBytes = (cmapDepth + 7) / 8;
                palette = new int[cmapFirst + cmapLength];
                for (int i = 0; i < cmapLength; i++) {
                    if (pos + entryBytes > data.length) return null;
                    palette[cmapFirst + i] = colorAt(data, pos, cmapDepth);
                    pos += entryBytes;
                }
            }

            int count = width * height;
            int[] pixels = new int[count];
            if (rle) {
                int written = 0;
                while (written < count) {
                    if (pos >= data.length) return null;
                    int packet = data[pos++] & 0xff;
                    int run = (packet & 0x7f) + 1;
                    if (written + run > count) run = count - written;
                    boolean repeated = (packet & 0x80) != 0;
                    if (repeated) {
                        int c = pixelAt(data, pos, baseType, bpp, descriptor, palette, cmapFirst);
                        pos += pixelBytes(baseType, bpp);
                        for (int i = 0; i < run; i++) pixels[written++] = c;
                    } else {
                        for (int i = 0; i < run; i++) {
                            pixels[written++] = pixelAt(data, pos, baseType, bpp, descriptor, palette, cmapFirst);
                            pos += pixelBytes(baseType, bpp);
                        }
                    }
                }
            } else {
                for (int i = 0; i < count; i++) {
                    if (pos > data.length) return null;
                    pixels[i] = pixelAt(data, pos, baseType, bpp, descriptor, palette, cmapFirst);
                    pos += pixelBytes(baseType, bpp);
                }
            }

            int[] ordered = new int[count];
            boolean top = (descriptor & 0x20) != 0;
            boolean right = (descriptor & 0x10) != 0;
            for (int y = 0; y < height; y++) {
                int srcY = top ? y : height - 1 - y;
                for (int x = 0; x < width; x++) {
                    int srcX = right ? width - 1 - x : x;
                    ordered[y * width + x] = pixels[srcY * width + srcX];
                }
            }
            return new Image(width, height, ordered);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Builds a Texture directly (call on the GL thread; the caller owns it). */
    public static Texture texture(FileHandle file) {
        if (file == null || !"tga".equalsIgnoreCase(file.extension())) return null;
        Pixmap p = pixmap(file.readBytes());
        if (p == null) return null;
        Texture t = new Texture(p);
        p.dispose();
        return t;
    }

    /** Builds a libGDX pixmap (call on the GL thread). */
    public static Pixmap pixmap(byte[] data) {
        Image image = read(data);
        if (image == null) return null;
        Pixmap p = new Pixmap(image.width, image.height, Pixmap.Format.RGBA8888);
        p.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < image.height; y++) {
            for (int x = 0; x < image.width; x++) {
                p.drawPixel(x, y, image.pixels[y * image.width + x]);
            }
        }
        return p;
    }

    private static int pixelBytes(int type, int bpp) {
        if (type == 3) return bpp == 16 ? 2 : 1;
        if (type == 1) return bpp == 16 ? 2 : 1;
        return bpp == 15 || bpp == 16 ? 2 : (bpp + 7) / 8;
    }

    private static int pixelAt(byte[] data, int pos, int type, int bpp, int descriptor, int[] palette, int cmapFirst) {
        if (type == 1) {
            int index = bpp == 16 ? u16(data, pos) : (data[pos] & 0xff);
            if (palette == null || index < 0 || index >= palette.length) return 0xff000000;
            return palette[index];
        }
        if (type == 3) {
            int gray = data[pos] & 0xff;
            int alpha = bpp == 16 ? data[pos + 1] & 0xff : 0xff;
            return gray << 24 | gray << 16 | gray << 8 | alpha;
        }
        if (bpp == 15 || bpp == 16) {
            int v = u16(data, pos);
            int r = ((v >> 10) & 0x1f) * 255 / 31;
            int g = ((v >> 5) & 0x1f) * 255 / 31;
            int b = (v & 0x1f) * 255 / 31;
            int a = (bpp == 16 && (descriptor & 0x0f) != 0 && (v & 0x8000) == 0) ? 0 : 255;
            return r << 24 | g << 16 | b << 8 | a;
        }
        int b = data[pos] & 0xff;
        int g = data[pos + 1] & 0xff;
        int r = data[pos + 2] & 0xff;
        int a = bpp == 32 ? data[pos + 3] & 0xff : 0xff;
        if (bpp == 32 && (descriptor & 0x0f) == 0) a = 0xff;
        return r << 24 | g << 16 | b << 8 | a;
    }

    private static int colorAt(byte[] data, int pos, int depth) {
        if (depth == 15 || depth == 16) {
            int v = u16(data, pos);
            int r = ((v >> 10) & 0x1f) * 255 / 31;
            int g = ((v >> 5) & 0x1f) * 255 / 31;
            int b = (v & 0x1f) * 255 / 31;
            return r << 24 | g << 16 | b << 8 | 0xff;
        }
        int b = data[pos] & 0xff;
        int g = data[pos + 1] & 0xff;
        int r = data[pos + 2] & 0xff;
        int a = depth == 32 ? data[pos + 3] & 0xff : 0xff;
        return r << 24 | g << 16 | b << 8 | a;
    }

    private static int u16(byte[] d, int p) {
        return (d[p] & 0xff) | ((d[p + 1] & 0xff) << 8);
    }
}
