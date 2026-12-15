package com.erp.backend.push;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** Small JWT signing for the push services: RS256 (Google) and ES256 (Apple). No library needed. */
final class Jwt {

    private Jwt() {
    }

    static PrivateKey privateKey(String pem, String algorithm) throws Exception {
        String body = pem.replace("\\n", "\n").replaceAll("-----(BEGIN|END) [A-Z ]*PRIVATE KEY-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)));
    }

    static String sign(String headerJson, String claimsJson, PrivateKey key, boolean ecdsa) throws Exception {
        String input = b64(headerJson.getBytes(StandardCharsets.UTF_8)) + "." + b64(claimsJson.getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance(ecdsa ? "SHA256withECDSA" : "SHA256withRSA");
        signer.initSign(key);
        signer.update(input.getBytes(StandardCharsets.US_ASCII));
        byte[] signature = signer.sign();
        return input + "." + b64(ecdsa ? derToJose(signature) : signature);
    }

    static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Java gives ECDSA signatures in DER; JWT wants the raw 64-byte R‖S. */
    static byte[] derToJose(byte[] der) {
        int offset = 2;
        if ((der[1] & 0xff) > 0x80) offset += (der[1] & 0x7f);
        int rLength = der[offset + 1];
        byte[] r = java.util.Arrays.copyOfRange(der, offset + 2, offset + 2 + rLength);
        offset = offset + 2 + rLength;
        int sLength = der[offset + 1];
        byte[] s = java.util.Arrays.copyOfRange(der, offset + 2, offset + 2 + sLength);
        byte[] out = new byte[64];
        copy(r, out, 0);
        copy(s, out, 32);
        return out;
    }

    private static void copy(byte[] value, byte[] out, int at) {
        int start = Math.max(0, value.length - 32);
        int length = value.length - start;
        System.arraycopy(value, start, out, at + 32 - length, length);
    }
}
