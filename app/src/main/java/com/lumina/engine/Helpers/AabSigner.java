package com.lumina.engine.Helpers;

import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Signs an Android App Bundle the way Play expects it: a detached PKCS#7 JAR signature
 * (META-INF/MANIFEST.MF, CERT.SF and CERT.RSA). apksig only understands APKs, so the JAR
 * signature is built directly here.
 */
public final class AabSigner {

    public static void sign(File in, File out, PrivateKey key, X509Certificate cert) throws Exception {
        LinkedHashMap<String, byte[]> digests = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(in)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory() || isSignatureFile(e.getName())) continue;
                digests.put(e.getName(), sha256(z.getInputStream(e)));
            }
        }

        Manifest manifest = new Manifest();
        Attributes main = manifest.getMainAttributes();
        main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        main.putValue("Created-By", "Nebulon Engine");
        main.putValue("Built-By", "Nebulon Engine");
        for (Map.Entry<String, byte[]> e : digests.entrySet()) {
            Attributes a = new Attributes();
            a.putValue("SHA-256-Digest", base64(e.getValue()));
            manifest.getEntries().put(e.getKey(), a);
        }
        ByteArrayOutputStream mfBytes = new ByteArrayOutputStream();
        manifest.write(mfBytes);
        byte[] mf = mfBytes.toByteArray();

        Manifest sf = new Manifest();
        Attributes sfm = sf.getMainAttributes();
        sfm.putValue("Signature-Version", "1.0");
        sfm.putValue("Created-By", "Nebulon Engine");
        sfm.putValue("SHA-256-Digest-Manifest", base64(sha256(mf)));
        ByteArrayOutputStream sfBytes = new ByteArrayOutputStream();
        sf.write(sfBytes);
        byte[] sfData = sfBytes.toByteArray();

        CMSSignedDataGenerator gen = new CMSSignedDataGenerator();
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(BouncyCastleProvider.PROVIDER_NAME).build(key);
        gen.addSignerInfoGenerator(new JcaSignerInfoGeneratorBuilder(
                new JcaDigestCalculatorProviderBuilder().setProvider(BouncyCastleProvider.PROVIDER_NAME).build())
                .build(signer, cert));
        gen.addCertificates(new JcaCertStore(Collections.singletonList(cert)));
        CMSSignedData pkcs7 = gen.generate(new CMSProcessableByteArray(sfData), false);

        try (JarOutputStream jo = new JarOutputStream(new BufferedOutputStream(new FileOutputStream(out)), manifest)) {
            try (ZipFile z = new ZipFile(in)) {
                Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.isDirectory() || isSignatureFile(e.getName())) continue;
                    JarEntry je = new JarEntry(e.getName());
                    je.setTime(e.getTime());
                    jo.putNextEntry(je);
                    try (InputStream is = z.getInputStream(e)) { copy(is, jo); }
                    jo.closeEntry();
                }
            }
            put(jo, "META-INF/CERT.SF", sfData);
            put(jo, "META-INF/CERT.RSA", pkcs7.getEncoded());
        }
    }

    private static boolean isSignatureFile(String n) {
        String u = n.toUpperCase(java.util.Locale.ROOT);
        return u.equals("META-INF/MANIFEST.MF") || u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC");
    }

    private static void put(JarOutputStream jo, String name, byte[] data) throws Exception {
        JarEntry e = new JarEntry(name);
        e.setTime(4102444800000L);
        jo.putNextEntry(e);
        jo.write(data);
        jo.closeEntry();
    }

    private static byte[] sha256(InputStream in) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = new BufferedInputStream(in)) {
            byte[] b = new byte[32768];
            int n;
            while ((n = is.read(b)) > 0) md.update(b, 0, n);
        }
        return md.digest();
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static String base64(byte[] data) {
        return android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] b = new byte[32768];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }

    private AabSigner() {}
}
