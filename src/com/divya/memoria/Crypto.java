package com.divya.memoria;

import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** AES-256 with a key derived from the user's passphrase. Nothing leaves the phone unencrypted. */
public class Crypto {

    private static final byte[] MAGIC = new byte[]{'M', 'E', 'M', 'A', '1'};
    private static final int ITERATIONS = 120000;

    public static byte[] encrypt(byte[] data, String passphrase) throws Exception {
        byte[] salt = new byte[16];
        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(salt);
        new SecureRandom().nextBytes(iv);
        SecretKey key = derive(passphrase, salt);
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(iv));
        byte[] ct = c.doFinal(data);
        byte[] out = new byte[MAGIC.length + salt.length + iv.length + ct.length];
        System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
        System.arraycopy(salt, 0, out, MAGIC.length, salt.length);
        System.arraycopy(iv, 0, out, MAGIC.length + salt.length, iv.length);
        System.arraycopy(ct, 0, out, MAGIC.length + salt.length + iv.length, ct.length);
        return out;
    }

    public static byte[] decrypt(byte[] data, String passphrase) throws Exception {
        if (data.length < MAGIC.length + 32) throw new Exception("not an encrypted file");
        for (int i = 0; i < MAGIC.length; i++) if (data[i] != MAGIC[i]) throw new Exception("not an encrypted file");
        byte[] salt = new byte[16];
        byte[] iv = new byte[16];
        System.arraycopy(data, MAGIC.length, salt, 0, 16);
        System.arraycopy(data, MAGIC.length + 16, iv, 0, 16);
        byte[] ct = new byte[data.length - MAGIC.length - 32];
        System.arraycopy(data, MAGIC.length + 32, ct, 0, ct.length);
        SecretKey key = derive(passphrase, salt);
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));
        return c.doFinal(ct);
    }

    private static SecretKey derive(String passphrase, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256);
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        return new SecretKeySpec(f.generateSecret(spec).getEncoded(), "AES");
    }
}
