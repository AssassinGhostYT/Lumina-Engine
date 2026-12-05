package com.lumina.engine.Helpers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.android.aapt.Resources;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Turns the already-built universal APK (+ the engine's proto resources) into a signed AAB. */
public final class AabExporter {

    public static File build(Context context, File apk, File out, String imgPath,
                             String pkg, int versionCode, String versionName, String label, boolean portrait) throws Exception {
        File base = new File(context.getCacheDir(), "template-base.aab");
        if (!base.isFile() || base.length() == 0) copyAsset(context, "files/template-base.aab", base);
        byte[] assetsPb = readAsset(context, "files/template-assets.pb");
        byte[] nativePb = readAsset(context, "files/template-native.pb");

        File unsigned = new File(out.getPath() + ".unsigned");
        byte[] icon = png(imgPath);
        try (ZipOutputStream zo = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(unsigned)));
             ZipFile tmpl = new ZipFile(base);
             ZipFile contents = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> te = tmpl.entries();
            while (te.hasMoreElements()) {
                ZipEntry e = te.nextElement();
                String n = e.getName();
                if (e.isDirectory()) continue;
                if (n.equals("base/manifest/AndroidManifest.xml")) {
                    byte[] patched = patch(readAll(tmpl.getInputStream(e)), pkg, versionCode, versionName, label, portrait).toByteArray();
                    put(zo, n, patched);
                } else if (n.equals("base/res/drawable/icon.png") && icon != null) {
                    put(zo, n, icon);
                } else if (!n.startsWith("META-INF/")) {
                    put(zo, n, readAll(tmpl.getInputStream(e)));
                }
            }
            put(zo, "base/assets.pb", assetsPb);
            put(zo, "base/native.pb", nativePb);
            Enumeration<? extends ZipEntry> ce = contents.entries();
            while (ce.hasMoreElements()) {
                ZipEntry e = ce.nextElement();
                if (e.isDirectory()) continue;
                String n = e.getName();
                String to = null;
                if (n.matches("classes\\d*\\.dex")) to = "base/dex/" + n;
                else if (n.startsWith("lib/")) to = "base/" + n;
                else if (n.startsWith("assets/")) to = "base/" + n;
                if (to == null || n.startsWith("META-INF/")) continue;
                put(zo, to, readAll(contents.getInputStream(e)));
            }
        }
        SigningManager.signAab(context, unsigned, out);
        unsigned.delete();
        return out;
    }

    private static Resources.XmlNode patch(byte[] proto, String pkg, int versionCode, String versionName,
                                           String label, boolean portrait) throws Exception {
        Resources.XmlNode root = Resources.XmlNode.parseFrom(proto);
        Resources.XmlNode fixed = patchNode(root, pkg, versionCode, versionName, label, portrait ? "portrait" : "landscape", portrait ? 1 : 0);
        return fixed;
    }

    private static Resources.XmlNode patchNode(Resources.XmlNode node, String pkg, int versionCode, String versionName,
                                               String label, String orient, int orientValue) {
        if (!node.hasElement()) return node;
        Resources.XmlElement e = node.getElement();
        Resources.XmlElement.Builder b = Resources.XmlElement.newBuilder()
                .setNamespaceUri(e.getNamespaceUri()).setName(e.getName());
        for (Resources.XmlNamespace ns : e.getNamespaceDeclarationList()) b.addNamespaceDeclaration(ns);
        for (Resources.XmlAttribute a : e.getAttributeList()) b.addAttribute(patchAttr(a, pkg, versionCode, versionName, label, orient, orientValue));
        for (Resources.XmlNode child : e.getChildList()) b.addChild(patchNode(child, pkg, versionCode, versionName, label, orient, orientValue));
        return Resources.XmlNode.newBuilder().setElement(b.build()).build();
    }

    private static Resources.XmlAttribute patchAttr(Resources.XmlAttribute a, String pkg, int versionCode,
                                                    String versionName, String label, String orient, int orientValue) {
        String n = a.getName();
        String v = a.getValue();
        Resources.Item compiled = a.hasCompiledItem() ? a.getCompiledItem() : null;
        int id = a.getResourceId();
        if (n.equals("package")) v = pkg;
        else if (n.equals("versionCode")) { v = String.valueOf(versionCode); compiled = intItem(versionCode); }
        else if (n.equals("versionName")) { v = versionName; compiled = null; }
        else if (n.equals("label") && "__LABEL__".equals(v)) { v = label; compiled = null; }
        else if (n.equals("hasCode")) { v = "true"; compiled = boolItem(true); }
        else if (n.equals("screenOrientation")) { v = orient; compiled = intItem(orientValue); }
        else if (v.contains("__PACKAGE__")) v = v.replace("__PACKAGE__", pkg);
        Resources.XmlAttribute.Builder b = Resources.XmlAttribute.newBuilder()
                .setNamespaceUri(a.getNamespaceUri()).setName(n).setValue(v).setResourceId(id);
        if (compiled != null) b.setCompiledItem(compiled);
        return b.build();
    }

    private static Resources.Item intItem(int v) {
        return Resources.Item.newBuilder().setPrim(Resources.Primitive.newBuilder().setIntDecimalValue(v)).build();
    }

    private static Resources.Item boolItem(boolean v) {
        return Resources.Item.newBuilder().setPrim(Resources.Primitive.newBuilder().setBooleanValue(v)).build();
    }

    private static byte[] png(String path) {
        if (path == null || path.isEmpty()) return null;
        try {
            Bitmap b = BitmapFactory.decodeFile(path);
            if (b == null) return readAll(new FileInputStream(path));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            b.recycle();
            return out.toByteArray();
        } catch (Throwable t) {
            try { return readAll(new FileInputStream(path)); } catch (Throwable ignored) { return null; }
        }
    }

    private static void copyAsset(Context context, String name, File to) throws Exception {
        File parent = to.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream in = context.getAssets().open(name); OutputStream out = new FileOutputStream(to)) {
            copy(in, out);
        }
    }

    private static byte[] readAsset(Context context, String name) throws Exception {
        try (InputStream in = context.getAssets().open(name)) { return readAll(in); }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out);
        return out.toByteArray();
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] b = new byte[32768];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        out.flush();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setTime(4102444800000L);
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    private AabExporter() {}
}
