package com.threethan.launcher.helper.adb;

import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import android.sun.security.x509.AlgorithmId;
import android.sun.security.x509.CertificateAlgorithmId;
import android.sun.security.x509.CertificateIssuerName;
import android.sun.security.x509.CertificateSerialNumber;
import android.sun.security.x509.CertificateSubjectName;
import android.sun.security.x509.CertificateValidity;
import android.sun.security.x509.CertificateVersion;
import android.sun.security.x509.CertificateX509Key;
import android.sun.security.x509.X500Name;
import android.sun.security.x509.X509CertImpl;
import android.sun.security.x509.X509CertInfo;

/**
 * The launcher's own adb client, which talks to the wireless debugging service of this headset.
 * Its key is generated once and kept in the app's files, so pairing is only needed one time.
 */
public class LocalAdbManager extends AbsAdbConnectionManager {
    private static LocalAdbManager instance;

    private final PrivateKey privateKey;
    private final Certificate certificate;

    public static synchronized LocalAdbManager getInstance(Context context) throws Exception {
        if (instance == null) instance = new LocalAdbManager(context.getApplicationContext());
        return instance;
    }

    private LocalAdbManager(Context context) throws Exception {
        setApi(Build.VERSION.SDK_INT);

        File keyFile = new File(context.getFilesDir(), "adb_key.pk8");
        File certFile = new File(context.getFilesDir(), "adb_cert.der");

        PrivateKey key = null;
        Certificate cert = null;
        if (keyFile.exists() && certFile.exists()) {
            try (FileInputStream keyIn = new FileInputStream(keyFile);
                 FileInputStream certIn = new FileInputStream(certFile)) {
                key = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(keyIn.readAllBytes()));
                cert = CertificateFactory.getInstance("X.509").generateCertificate(certIn);
            } catch (Exception ignored) {
                key = null;
                cert = null;
            }
        }
        if (key == null) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048, new SecureRandom());
            KeyPair pair = generator.generateKeyPair();
            key = pair.getPrivate();
            cert = createCertificate(pair);
            try (FileOutputStream keyOut = new FileOutputStream(keyFile);
                 FileOutputStream certOut = new FileOutputStream(certFile)) {
                keyOut.write(key.getEncoded());
                certOut.write(cert.getEncoded());
            }
        }
        privateKey = key;
        certificate = cert;
    }

    /** A self signed certificate, which is all adb asks for */
    private static Certificate createCertificate(KeyPair pair) throws Exception {
        final String algorithm = "SHA512withRSA";
        final X500Name name = new X500Name("CN=Nexus Launcher");
        final long now = System.currentTimeMillis();

        X509CertInfo info = new X509CertInfo();
        info.set(X509CertInfo.VERSION, new CertificateVersion(CertificateVersion.V3));
        info.set(X509CertInfo.SERIAL_NUMBER, new CertificateSerialNumber(new BigInteger(64, new SecureRandom())));
        info.set(X509CertInfo.ALGORITHM_ID, new CertificateAlgorithmId(AlgorithmId.get(algorithm)));
        setNames(info, name);
        info.set(X509CertInfo.KEY, new CertificateX509Key(pair.getPublic()));
        info.set(X509CertInfo.VALIDITY, new CertificateValidity(
                new Date(now), new Date(now + 20L * 365 * 24 * 60 * 60 * 1000)));

        X509CertImpl cert = new X509CertImpl(info);
        cert.sign(pair.getPrivate(), algorithm);
        return cert;
    }

    /**
     * Newer versions of the library want the names wrapped, older ones want them as they are,
     * and each throws "class type invalid" for the other way.
     */
    private static void setNames(X509CertInfo info, X500Name name) throws Exception {
        try {
            info.set(X509CertInfo.SUBJECT, new CertificateSubjectName(name));
            info.set(X509CertInfo.ISSUER, new CertificateIssuerName(name));
        } catch (Exception wrapped) {
            info.set(X509CertInfo.SUBJECT, name);
            info.set(X509CertInfo.ISSUER, name);
        }
    }

    @NonNull
    @Override
    public PrivateKey getPrivateKey() {
        return privateKey;
    }

    @NonNull
    @Override
    public Certificate getCertificate() {
        return certificate;
    }

    @NonNull
    @Override
    public String getDeviceName() {
        return "NexusLauncher";
    }
}
