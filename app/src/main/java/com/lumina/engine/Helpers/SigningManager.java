package com.lumina.engine.Helpers;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.common.collect.ImmutableList;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;

/**
 * One upload/release key per installation. It is generated on first use, saved in the app's private
 * storage and can be exported/imported so the same signature can be reused (Play Store update key).
 */
public final class SigningManager {
    public static final String ALIAS = "nebulon-upload";
    public static final String FILE = "signing/nebulon-upload.p12";

    public static final class Info {
        public final String alias, sha1, sha256, password, path, subject;
        public final long created;
        Info(String alias, String sha1, String sha256, String password, String path, String subject, long created) {
            this.alias = alias; this.sha1 = sha1; this.sha256 = sha256; this.password = password;
            this.path = path; this.subject = subject; this.created = created;
        }
    }

    private static boolean bcReady;

    private static synchronized void initBc() {
        if (bcReady) return;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null)
            Security.addProvider(new BouncyCastleProvider());
        bcReady = true;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("signing", Context.MODE_PRIVATE);
    }

    public static File keyFile(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    private static String password(Context c) {
        SharedPreferences p = prefs(c);
        String pw = p.getString("password", null);
        if (pw == null || pw.length() < 8) {
            pw = randomPassword();
            p.edit().putString("password", pw).apply();
        }
        return pw;
    }

    private static String randomPassword() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 24; i++) b.append(chars.charAt(r.nextInt(chars.length())));
        return b.toString();
    }

    public static synchronized Info ensure(Context c) {
        try {
            File f = keyFile(c);
            if (!f.exists() || f.length() == 0) generate(c);
            return info(c);
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    private static Info info(Context c) throws Exception {
        initBc();
        KeyStore ks = load(c);
        String pw = password(c);
        Certificate cert = ks.getCertificate(ALIAS);
        if (!(cert instanceof X509Certificate)) throw new IllegalStateException("No upload certificate");
        X509Certificate x = (X509Certificate) cert;
        return new Info(ALIAS, digest("SHA-1", x.getEncoded()), digest("SHA-256", x.getEncoded()),
                pw, keyFile(c).getAbsolutePath(), x.getSubjectX500Principal().getName(),
                x.getNotBefore().getTime());
    }

    private static String digest(String alg, byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance(alg).digest(data);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length; i++) {
            if (i > 0) b.append(':');
            b.append(String.format("%02X", d[i] & 0xff));
        }
        return b.toString();
    }

    private static KeyStore load(Context c) throws Exception {
        initBc();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keyFile(c))) {
            ks.load(in, password(c).toCharArray());
        }
        return ks;
    }

    public static synchronized void generate(Context c) throws Exception {
        initBc();
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();
        long now = System.currentTimeMillis();
        X500Name subject = new X500Name("CN=Nebulon Upload, OU=Games, O=Nebulon Engine, C=US");
        BigInteger serial = new BigInteger(63, new SecureRandom()).abs().add(BigInteger.ONE);
        JcaX509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(
                subject, serial, new Date(now - 86400000L), new Date(now + 30L * 365 * 86400000L), subject, kp.getPublic());
        b.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        b.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        ContentSigner cs = new JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(BouncyCastleProvider.PROVIDER_NAME).build(kp.getPrivate());
        X509Certificate cert = new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME).getCertificate(b.build(cs));
        cert.checkValidity(new Date());
        cert.verify(kp.getPublic());

        String pw = password(c);
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, pw.toCharArray());
        ks.setKeyEntry(ALIAS, kp.getPrivate(), pw.toCharArray(), new Certificate[]{cert});
        File f = keyFile(c);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            ks.store(out, pw.toCharArray());
        }
        if (!tmp.renameTo(f)) {
            try (FileOutputStream out = new FileOutputStream(f)) {
                java.nio.file.Files.copy(tmp.toPath(), out);
            }
            tmp.delete();
        }
    }

    public static synchronized Info regenerate(Context c) throws Exception {
        File f = keyFile(c);
        if (f.exists()) f.delete();
        prefs(c).edit().remove("password").apply();
        generate(c);
        return info(c);
    }

    /** Export the PKCS#12 upload key. The password is shown in the signing dialog. */
    public static synchronized void export(Context c, OutputStream out) throws Exception {
        ensure(c);
        try (InputStream in = new FileInputStream(keyFile(c))) {
            copy(in, out);
        }
    }

    public static synchronized Info importKey(Context c, InputStream in, char[] externalPassword) throws Exception {
        initBc();
        byte[] data = readAll(in);
        KeyStore source = tryLoad("PKCS12", data, externalPassword);
        if (source == null) source = tryLoad("JKS", data, externalPassword);
        if (source == null) throw new IllegalArgumentException("Wrong password or unsupported key format");
        String found = null;
        for (Enumeration<String> e = source.aliases(); e.hasMoreElements(); ) {
            String a = e.nextElement();
            if (source.isKeyEntry(a)) { found = a; break; }
        }
        if (found == null) throw new IllegalArgumentException("The file has no private key");
        Key key = source.getKey(found, externalPassword);
        Certificate cert = source.getCertificate(found);
        if (!(key instanceof PrivateKey) || cert == null) throw new IllegalArgumentException("Invalid private key");
        String pw = password(c);
        KeyStore dst = KeyStore.getInstance("PKCS12");
        dst.load(null, pw.toCharArray());
        dst.setKeyEntry(ALIAS, key, pw.toCharArray(), new Certificate[]{cert});
        File f = keyFile(c);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        try (OutputStream out = new FileOutputStream(f)) {
            dst.store(out, pw.toCharArray());
        }
        return info(c);
    }

    private static KeyStore tryLoad(String type, byte[] data, char[] pw) {
        try {
            KeyStore ks = KeyStore.getInstance(type);
            ks.load(new ByteArrayInputStream(data), pw);
            return ks;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static synchronized void signApk(Context c, String in, String out) throws Exception {
        initBc();
        ensure(c);
        KeyStore ks = load(c);
        String pw = password(c);
        PrivateKey key = (PrivateKey) ks.getKey(ALIAS, pw.toCharArray());
        X509Certificate cert = (X509Certificate) ks.getCertificate(ALIAS);
        new com.android.apksig.ApkSigner.Builder(ImmutableList.of(
                new com.android.apksig.ApkSigner.SignerConfig.Builder("nebulon", key, List.of(cert)).build()))
                .setCreatedBy("Nebulon Engine")
                .setMinSdkVersion(21)
                .setInputApk(new File(in))
                .setOutputApk(new File(out))
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build().sign();
    }

    public static synchronized void signAab(Context c, File in, File out) throws Exception {
        ensure(c);
        KeyStore ks = load(c);
        String pw = password(c);
        PrivateKey key = (PrivateKey) ks.getKey(ALIAS, pw.toCharArray());
        X509Certificate cert = (X509Certificate) ks.getCertificate(ALIAS);
        AabSigner.sign(in, out, key, cert);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        copy(in, b);
        return b.toByteArray();
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }

    private SigningManager() {}
}
