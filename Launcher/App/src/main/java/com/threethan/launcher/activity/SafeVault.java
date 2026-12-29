package com.threethan.launcher.activity;

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;

final class SafeVault {
    static byte[] derive(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password,salt,600000,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
            Arrays.fill(password,'\0');
        }
    }

    private final AesGcmHkdfStreaming stream;
    SafeVault(byte[] key) throws GeneralSecurityException {
        stream = new AesGcmHkdfStreaming(key, "HmacSha256", 32, 65536, 0);
    }

    private DataInputStream open(File file) throws Exception {
        FileInputStream raw = new FileInputStream(file);
        try {
            return new DataInputStream(stream.newDecryptingStream(raw, file.getName().getBytes(UTF_8)));
        } catch (Exception e) {
            raw.close();
            throw e;
        }
    }

    String name(File file) throws Exception {
        try (DataInputStream in = open(file)) { return in.readUTF(); }
    }

    InputStream content(File file) throws Exception {
        DataInputStream in = open(file);
        try {
            in.readUTF();
            return in;
        } catch (IOException e) {
            in.close();
            throw e;
        }
    }

    static byte[] copy(InputStream input, OutputStream output) throws Exception {
        return copy(input, output, -1);
    }

    private static byte[] copy(InputStream input, OutputStream output, long expectedSize) throws Exception {
        long total = 0;
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        int n;
        while ((n = input.read(buffer)) != -1) {
            total += n;
            hash.update(buffer,0,n);
            if (output != null) output.write(buffer,0,n);
        }
        if (expectedSize >= 0 && total != expectedSize) throw new EOFException();
        return hash.digest();
    }

    byte[] exportFile(File file, OutputStream out) throws Exception {
        try (InputStream in = content(file)) {
            return copy(in,out);
        }
    }

    File store(File dir, String name, InputStream input, long expectedSize) throws Exception {
        File file = new File(dir, UUID.randomUUID()+".vault");
        File temp = new File(dir, file.getName()+".part");
        try {
            byte[] original;
            try (FileOutputStream raw = new FileOutputStream(temp);
                 DataOutputStream out = new DataOutputStream(stream.newEncryptingStream(raw, file.getName().getBytes(UTF_8)))) {
                out.writeUTF(name);
                original = copy(input,out,expectedSize);
            }
            try (RandomAccessFile sync = new RandomAccessFile(temp,"rw")) { sync.getFD().sync(); }
            if (!temp.renameTo(file)) throw new IOException();
            if (!MessageDigest.isEqual(original,exportFile(file,null))) throw new IOException();
            return file;
        } catch (Exception e) {
            temp.delete();
            file.delete();
            throw e;
        }
    }
}
