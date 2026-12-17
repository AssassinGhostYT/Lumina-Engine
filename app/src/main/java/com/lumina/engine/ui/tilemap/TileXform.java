package com.lumina.engine.ui.tilemap;

/**
 * Per-cell tile transform used by the tile layers.
 *
 * <p>Packed in 4 bits: bit 0 mirrors horizontally, bit 1 mirrors vertically and bits 2-3 store a
 * 0..3 clockwise rotation in 90 degree steps. The transforms are composed "mirror X, then mirror Y,
 * then rotate", matching the order used when the map is drawn and when the atlas is baked.</p>
 */
public final class TileXform {
    public static final int MASK = 0x0F;
    public static final int NONE = 0;
    public static final int FLIP_H = 1;
    public static final int FLIP_V = 2;

    private TileXform() {}

    public static boolean flipH(int flags) { return (flags & FLIP_H) != 0; }

    public static boolean flipV(int flags) { return (flags & FLIP_V) != 0; }

    public static int rotation(int flags) { return (flags >> 2) & 3; }

    /** Canonical packed flags: H and V are never both set (they fold into a 180 degree rotation). */
    public static int normalize(int flags) {
        int f = flags & MASK;
        if ((f & FLIP_H) != 0 && (f & FLIP_V) != 0) {
            int r = ((((f >> 2) & 3) + 2) & 3) << 2;
            f = (f & ~(FLIP_H | FLIP_V)) | r;
        }
        return f & MASK;
    }

    public static int toggleFlipH(int flags) { return normalize(flags) ^ FLIP_H; }

    public static int toggleFlipV(int flags) { return normalize(flags) ^ FLIP_V; }

    public static int withRotation(int flags, int quarterTurns) {
        int r = ((rotation(flags) + quarterTurns) % 4 + 4) % 4;
        return (normalize(flags) & 3) | (r << 2);
    }

    /** Rotates the transform 90 degrees clockwise. */
    public static int rotateCw(int flags) {
        int[] target = mul(R, matrix(flags));
        for (int f = 0; f < 16; f++) {
            if ((f & FLIP_H) != 0 && (f & FLIP_V) != 0) continue;
            if (same(target, matrix(f))) return f;
        }
        return withRotation(flags, 1);
    }

    public static int rotateCcw(int flags) {
        int f = normalize(flags);
        for (int i = 0; i < 3; i++) f = rotateCw(f);
        return f;
    }

    public static boolean isIdentity(int flags) { return normalize(flags) == 0; }

    /**
     * Composes two transforms: the result applies {@code inner} first and then {@code outer}
     * (used to paint a saved pattern with the current brush transform on top of each cell).
     */
    public static int compose(int inner, int outer) {
        int in = normalize(inner), out = normalize(outer);
        if (out == 0) return in;
        if (in == 0) return out;
        int[] target = mul(matrix(out), matrix(in));
        for (int f = 0; f < 16; f++) {
            if ((f & FLIP_H) != 0 && (f & FLIP_V) != 0) continue;
            if (same(target, matrix(f))) return f;
        }
        return out;
    }

    public static String describe(int flags) {
        int f = normalize(flags);
        if (f == 0) return "";
        boolean h = flipH(f), v = flipV(f);
        int r = rotation(f);
        if (h && v) {
            h = false;
            v = false;
            r = (r + 2) & 3;
        }
        StringBuilder sb = new StringBuilder();
        if (h) sb.append('H');
        if (v) { if (sb.length() > 0) sb.append('+'); sb.append('V'); }
        if (r != 0) {
            if (sb.length() > 0) sb.append('+');
            sb.append(r * 90).append('\u00B0');
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 2x2 integer matrices

    /** matrix = {a, b, c, d} for {@code [a b; c d]}. */
    private static final int[] H = {-1, 0, 0, 1};
    private static final int[] V = {1, 0, 0, -1};
    private static final int[] R = {0, -1, 1, 0};

    private static int[] mul(int[] a, int[] b) {
        return new int[]{
                a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3],
                a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3]
        };
    }

    private static boolean same(int[] a, int[] b) {
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3];
    }

    /** Composition matrix for the flags: {@code p' = Rotate^r * MirrorV^v * MirrorH^h * p}. */
    static int[] matrix(int flags) {
        int f = normalize(flags);
        int[] m = {1, 0, 0, 1};
        int r = rotation(f);
        for (int i = 0; i < r; i++) m = mul(m, R);
        if (flipV(f)) m = mul(m, V);
        if (flipH(f)) m = mul(m, H);
        return m;
    }
}
