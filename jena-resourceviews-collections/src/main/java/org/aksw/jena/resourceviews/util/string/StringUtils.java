package org.aksw.jena.resourceviews.util.string;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

// Trimmed from aksw-commons 0.9.13: only md5Hash (used by Skolemize) and its helper retained.
public class StringUtils
{
    /**
     * calculate md5 hash of the string
     *
     * @param bytes
     * @return
     */
    public static String md5Hash(byte[] bytes)
    {
        MessageDigest md5 = null;
        try {
            md5 = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
        md5.reset();
        md5.update(bytes);
        byte[] rawResult = md5.digest();

        return bytesToHexString(rawResult);
    }

    public static String bytesToHexString(byte[] bytes) {
        String result = "";
        for (int i = 0; i < bytes.length; i++) {
            int value = 0xff & bytes[i];

            if(value < 16) {
                result += "0";
            }

            result += Integer.toHexString(value);
        }

        return result;
    }

    public static String md5Hash(String string) {
        return md5Hash(string.getBytes());
    }
}
