package com.lumina.engine.Helpers;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Basic Unity .mat reader. It keeps the material name, the main color and the main texture (resolved through the
 * GUID -> path map of a .unitypackage); the GLB applier uses that to recreate a simple PBR material.
 */
public final class UnityMaterial {
    private static final Pattern NAME = Pattern.compile("(?m)^\\s*m_Name:\\s*(.+?)\\s*$");
    private static final Pattern COLOR = Pattern.compile("(?s)_(?:Base)?Color:\\s*\\{([^}]*)\\}");
    private static final Pattern TEXTURE = Pattern.compile("(?s)_(?:MainTex|BaseMap|BaseColorMap):.*?m_Texture:\\s*\\{[^}]*\\}");
    private static final Pattern GUID = Pattern.compile("guid:\\s*([0-9a-fA-F]+)");
    private static final Pattern CHANNEL = Pattern.compile("([rgba]):\\s*([-+0-9.eE]+)");

    public final String name;
    public final String packageRoot;
    public final String texturePath;
    public final float r;
    public final float g;
    public final float b;
    public final float a;

    private UnityMaterial(String name, String packageRoot, String texturePath, float r, float g, float b, float a) {
        this.name = name;
        this.packageRoot = packageRoot;
        this.texturePath = texturePath;
        this.r = r;
        this.g = g;
        this.b = b;
        this.a = a;
    }

    public static List<UnityMaterial> readPackage(File root, Map<String, String> guidPaths, String packageRoot) {
        List<UnityMaterial> out = new ArrayList<UnityMaterial>();
        walk(root, root, guidPaths, packageRoot, out);
        return out;
    }

    public static List<UnityMaterial> forRoot(List<UnityMaterial> all, String root) {
        List<UnityMaterial> out = new ArrayList<UnityMaterial>();
        if (all == null) return out;
        for (UnityMaterial m : all) if (root.equals(m.packageRoot)) out.add(m);
        return out;
    }

    private static void walk(File root, File dir, Map<String, String> guids, String packageRoot, List<UnityMaterial> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                walk(root, f, guids, packageRoot, out);
            } else if (f.getName().toLowerCase().endsWith(".mat")) {
                UnityMaterial m = parse(f, guids, packageRoot);
                if (m != null) out.add(m);
            }
        }
    }

    private static UnityMaterial parse(File file, Map<String, String> guids, String packageRoot) {
        try {
            String text = readText(file);
            Matcher nameMatcher = NAME.matcher(text);
            String name = nameMatcher.find() ? nameMatcher.group(1).trim() : file.getName();
            if (name.length() == 0) name = file.getName();

            float r = 1, g = 1, b = 1, a = 1;
            Matcher colorMatcher = COLOR.matcher(text);
            if (colorMatcher.find()) {
                Matcher ch = CHANNEL.matcher(colorMatcher.group(1));
                while (ch.find()) {
                    float v = Float.parseFloat(ch.group(2));
                    if ("r".equals(ch.group(1))) r = v;
                    else if ("g".equals(ch.group(1))) g = v;
                    else if ("b".equals(ch.group(1))) b = v;
                    else if ("a".equals(ch.group(1))) a = v;
                }
            }

            String texture = null;
            Matcher textureMatcher = TEXTURE.matcher(text);
            if (textureMatcher.find()) {
                Matcher guid = GUID.matcher(textureMatcher.group());
                if (guid.find()) {
                    String id = guid.group(1);
                    texture = guids.get(id);
                    if (texture == null) texture = guids.get(id.toLowerCase());
                }
            }
            if (texture != null) {
                texture = texture.replace('\\', '/');
                while (texture.startsWith("/")) texture = texture.substring(1);
            }
            return new UnityMaterial(name, packageRoot, texture, clamp(r), clamp(g), clamp(b), clamp(a));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static String readText(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] data = new byte[(int) Math.min(f.length(), 1024 * 1024)];
            int n = 0;
            while (n < data.length) {
                int read = in.read(data, n, data.length - n);
                if (read < 0) break;
                n += read;
            }
            return new String(data, 0, n, StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
