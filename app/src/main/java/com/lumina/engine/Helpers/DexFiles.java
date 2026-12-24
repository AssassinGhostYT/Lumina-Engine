package com.lumina.engine.Helpers;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Safe publishing and loading of the compiled scene dex.
 *
 * <p>ART keeps the compiled dex mapped (and reads class/method metadata from it lazily) while a scene runs.
 * Overwriting {@code dex/scenes.dex} in place truncates the same inode under that mapping, which can corrupt
 * class metadata and crash the process (GC heap verification, static trampolines). Publishing through a fresh
 * file + rename replaces the directory entry and leaves the old inode intact for classes that are still loaded.</p>
 *
 * <p>For {@link dalvik.system.DexClassLoader} a private snapshot under the app cache is used so the loader never
 * depends on a file in shared storage that another build or app can change underneath it.</p>
 */
public final class DexFiles {
    private static final Object LOCK = new Object();
    /** Old snapshots are kept long enough for running scenes; only clearly stale ones are cleaned. */
    private static final long SNAPSHOT_TTL_MS = 6L * 60L * 60L * 1000L;

    private DexFiles() {
    }

    /** Atomically replaces {@code target} with the contents of {@code source}. */
    public static boolean publish(File source, File target) {
        if (source == null || target == null || !source.isFile()) return false;
        File targetAbs = target.getAbsoluteFile();
        File dir = targetAbs.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return false;
        final long previousStamp = targetAbs.exists() ? targetAbs.lastModified() : 0L;
        File tmp = new File(dir, "." + targetAbs.getName() + "." + System.nanoTime() + ".tmp");
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(tmp);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            out.getFD().sync();
            out.close();
            out = null;
            in.close();
            in = null;
            if (tmp.length() <= 0) return false;
            long now = System.currentTimeMillis();
            // Keep the stamp distinct even on filesystems with one-second modification time granularity.
            long stamp = now > previousStamp + 1000L ? now : previousStamp + 1000L;
            tmp.setLastModified(stamp);
            if (!tmp.renameTo(targetAbs)) {
                // Unlinking first is still safe for active readers: their open descriptor / mmap keeps the old inode.
                if (targetAbs.exists() && !targetAbs.delete()) return false;
                if (!tmp.renameTo(targetAbs)) return false;
            }
            targetAbs.setLastModified(stamp);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Returns an immutable private copy of {@code source} for {@link dalvik.system.DexClassLoader}, keyed by
     * the source path, size and modification time. Falls back to {@code source} when no cache directory is
     * available or the copy cannot be written.
     */
    public static File snapshot(File cacheRoot, File source) {
        if (source == null || !source.isFile() || source.length() <= 0) return null;
        if (cacheRoot == null) return source;
        String key;
        try {
            key = Integer.toHexString(source.getCanonicalPath().hashCode());
        } catch (Throwable t) {
            key = Integer.toHexString(source.getAbsolutePath().hashCode());
        }
        File dir = new File(cacheRoot, "lumina-dex");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return source;
        String name = "d" + key + "-" + source.lastModified() + "-" + source.length() + ".dex";
        File out = new File(dir, name);
        if (out.isFile() && out.length() == source.length()) return out;
        synchronized (LOCK) {
            if (out.isFile() && out.length() == source.length()) return out;
            if (!publish(source, out)) return source;
            cleanup(dir, "d" + key + "-", name);
            return out;
        }
    }

    @SuppressWarnings("ResultOfMethodCallIgnored")
    private static void cleanup(File dir, String prefix, String keep) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            long now = System.currentTimeMillis();
            for (File f : files) {
                if (f == null) continue;
                String n = f.getName();
                if (!n.startsWith(prefix) || n.equals(keep) || !n.endsWith(".dex")) continue;
                // Unlinking old snapshots is safe with an active mmap, but wait a while in case a stage opens it late.
                if (now - f.lastModified() > SNAPSHOT_TTL_MS) f.delete();
            }
        } catch (Throwable ignored) {
        }
    }
}
