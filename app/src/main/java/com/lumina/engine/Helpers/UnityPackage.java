package com.lumina.engine.Helpers;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Extracts a Unity .unitypackage (a gzipped tar with one folder per asset GUID: "asset", "pathname", "preview.png").
 * The editor then imports the FBX/OBJ/glTF models and PNG/JPG/TGA textures it finds, keeping the original folder
 * layout so models can find their textures. Unity prefabs/materials stay outside this format translation.
 */
public final class UnityPackage {
    private UnityPackage() {
    }

    public static boolean isPackage(File file) {
        return file != null && file.isFile() && file.getName().toLowerCase().endsWith(".unitypackage");
    }

    /** Extraction result plus the GUID -> project path map used by Unity materials. */
    public static final class Result {
        public int extracted;
        public final Map<String, String> guidPaths = new LinkedHashMap<String, String>();
    }

    /**
     * Writes the package contents under {@code outDir}, using each asset's "pathname". The caller owns
     * {@code outDir} and may delete it afterwards.
     */
    public static Result extractWithGuids(File pkg, File outDir) throws IOException {
        File raw = new File(outDir.getParentFile(), outDir.getName() + ".raw");
        deleteTree(raw);
        deleteTree(outDir);
        if (!raw.mkdirs() || !outDir.mkdirs()) throw new IOException("cannot create import folders");

        Result result = new Result();
        int entries = untar(pkg, raw);
        File[] groups = raw.listFiles();
        if (groups != null) for (File group : groups) {
            if (!group.isDirectory()) continue;
            File pathname = new File(group, "pathname");
            File asset = new File(group, "asset");
            if (!pathname.isFile() || !asset.isFile()) continue;
            String path = readText(pathname).trim();
            if (path.startsWith("\uFEFF")) path = path.substring(1);
            if (path.length() == 0) continue;
            path = safePath(path);
            if (path.length() == 0) continue;
            File to = new File(outDir, path);
            File parent = to.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) continue;
            copy(asset, to);
            result.guidPaths.put(group.getName(), path);
            result.extracted++;
        }
        deleteTree(raw);
        if (entries == 0) throw new IOException("not a .unitypackage");
        return result;
    }

    /** Writes the package contents under {@code outDir} and returns the number of extracted files. */
    public static int extract(File pkg, File outDir) throws IOException {
        return extractWithGuids(pkg, outDir).extracted;
    }

    /** Parses a tar (optionally gzip-compressed) into {@code raw}; returns the number of file entries. */
    private static int untar(File pkg, File raw) throws IOException {
        InputStream base = new BufferedInputStream(new FileInputStream(pkg), 64 * 1024);
        base.mark(2);
        int a = base.read();
        int b = base.read();
        base.reset();
        InputStream in = (a == 0x1f && b == 0x8b) ? new GZIPInputStream(base, 64 * 1024) : base;
        int entries = 0;
        String longName = null;
        byte[] header = new byte[512];
        try {
            while (readFully(in, header, 512)) {
                if (allZero(header)) break;
                String name = cstr(header, 0, 100);
                long size = tarNumber(header, 124, 12);
                int type = header[156] & 0xff;
                String prefix = cstr(header, 345, 155);
                if (prefix.length() > 0) name = prefix + "/" + name;
                if (longName != null) {
                    name = longName;
                    longName = null;
                }
                if (size < 0 || size > Integer.MAX_VALUE) throw new IOException("bad tar entry");
                if (type == 'L') {
                    byte[] data = new byte[(int) size];
                    readFully(in, data, data.length);
                    skipPadding(in, size);
                    longName = cstr(data, 0, data.length).trim();
                    continue;
                }
                if (type == 'x' || type == 'g' || type == 'K') {
                    skipFully(in, size + padding(size));
                    continue;
                }
                if (type == '0' || type == 0 || type == '7') {
                    String safe = safePath(name);
                    if (safe.length() > 0 && !safe.endsWith("/")) {
                        File out = new File(raw, safe);
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        if (out.isDirectory()) {
                            skipFully(in, size + padding(size));
                            continue;
                        }
                        OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 64 * 1024);
                        try {
                            copyFully(in, os, size);
                        } finally {
                            os.close();
                        }
                        entries++;
                    } else {
                        skipFully(in, size);
                    }
                    skipPadding(in, size);
                } else {
                    skipFully(in, size + padding(size));
                }
            }
        } finally {
            in.close();
        }
        return entries;
    }

    private static String readText(File f) throws IOException {
        byte[] data = new byte[(int) Math.min(f.length(), 4096)];
        InputStream in = new FileInputStream(f);
        try {
            int n = 0;
            while (n < data.length) {
                int r = in.read(data, n, data.length - n);
                if (r < 0) break;
                n += r;
            }
            return new String(data, 0, n, StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static String safePath(String path) {
        path = path.replace('\\', '/').trim();
        while (path.startsWith("/")) path = path.substring(1);
        StringBuilder out = new StringBuilder();
        for (String part : path.split("/")) {
            if (part.length() == 0 || part.equals(".") || part.equals("..")) continue;
            if (out.length() > 0) out.append('/');
            out.append(part);
        }
        return out.toString();
    }

    private static void copy(File from, File to) throws IOException {
        InputStream in = new BufferedInputStream(new FileInputStream(from), 64 * 1024);
        OutputStream out = new BufferedOutputStream(new FileOutputStream(to), 64 * 1024);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
    }

    private static void copyFully(InputStream in, OutputStream out, long count) throws IOException {
        byte[] buf = new byte[64 * 1024];
        while (count > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, count));
            if (n < 0) throw new IOException("unexpected end of tar");
            out.write(buf, 0, n);
            count -= n;
        }
    }

    private static void skipFully(InputStream in, long count) throws IOException {
        while (count > 0) {
            long n = in.skip(count);
            if (n <= 0) {
                if (in.read() < 0) throw new IOException("unexpected end of tar");
                n = 1;
            }
            count -= n;
        }
    }

    private static void skipPadding(InputStream in, long size) throws IOException {
        skipFully(in, padding(size));
    }

    private static long padding(long size) {
        long rem = size % 512;
        return rem == 0 ? 0 : 512 - rem;
    }

    private static boolean readFully(InputStream in, byte[] data, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(data, off, len - off);
            if (n < 0) return off > 0 && off == len;
            off += n;
        }
        return true;
    }

    private static boolean allZero(byte[] b) {
        for (byte v : b) if (v != 0) return false;
        return true;
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        int max = Math.min(b.length, off + len);
        while (end < max && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8);
    }

    private static long tarNumber(byte[] b, int off, int len) {
        if ((b[off] & 0x80) != 0) {
            long v = b[off] & 0x7f;
            for (int i = 1; i < len; i++) v = (v << 8) | (b[off + i] & 0xff);
            return v;
        }
        String s = cstr(b, off, len).trim();
        if (s.length() == 0) return 0;
        try {
            return Long.parseLong(s, 8);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] files = f.listFiles();
        if (files != null) for (File c : files) deleteTree(c);
        f.delete();
    }
}
