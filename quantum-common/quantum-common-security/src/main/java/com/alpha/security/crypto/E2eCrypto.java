package com.alpha.security.crypto;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.List;

/**
 * 线协议 v1 的密码学原语，只用 JDK 标准 API：
 * P-256 ECDH、HKDF-SHA256（RFC 5869）、AES-256-GCM（128 位 tag）、ECDSA-SHA256（输出 P1363 r||s）。
 */
final class E2eCrypto {

    static final ECParameterSpec P256 = p256();

    private static final int FIELD_BYTES = 32;
    private static final int POINT_BYTES = 1 + 2 * FIELD_BYTES;
    private static final int TAG_BITS = 128;
    private static final int HASH_BYTES = 32;
    private static final BigInteger P = ((ECFieldFp) P256.getCurve().getField()).getP();

    private E2eCrypto() {
    }

    static KeyPair generateKeyPair(SecureRandom random) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), random);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("P-256 不可用", e);
        }
    }

    /** 未压缩点编码：0x04 || X(32) || Y(32)。 */
    static byte[] encodePoint(ECPublicKey key) {
        byte[] out = new byte[POINT_BYTES];
        out[0] = 0x04;
        writeFixed(key.getW().getAffineX(), out, 1);
        writeFixed(key.getW().getAffineY(), out, 1 + FIELD_BYTES);
        return out;
    }

    /**
     * 解析并校验对端未压缩公钥：长度 65、前缀 0x04、坐标在域内且点在曲线上（P-256 余因子为 1，在曲线上即在素数阶子群内）。
     */
    static ECPublicKey decodePoint(byte[] point) throws GeneralSecurityException {
        if (point == null || point.length != POINT_BYTES || point[0] != 0x04) {
            throw new InvalidKeyException("not an uncompressed P-256 point");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(point, 1, 1 + FIELD_BYTES));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(point, 1 + FIELD_BYTES, POINT_BYTES));
        if (x.compareTo(P) >= 0 || y.compareTo(P) >= 0 || !y.multiply(y).mod(P).equals(curveRhs(x))) {
            throw new InvalidKeyException("point is not on P-256");
        }
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), P256));
    }

    /** ECDH 共享秘密（X 坐标 32 字节，与 WebCrypto deriveBits(256) 一致）。 */
    static byte[] ecdh(PrivateKey privateKey, PublicKey peer) throws GeneralSecurityException {
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(privateKey);
        agreement.doPhase(peer, true);
        return agreement.generateSecret();
    }

    /** HKDF-SHA256（RFC 5869）：extract 后 expand 到 length 字节。 */
    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
        if (length <= 0 || length > 255 * HASH_BYTES) {
            throw new IllegalArgumentException("invalid HKDF length");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(salt == null || salt.length == 0 ? new byte[HASH_BYTES] : salt, "HmacSHA256"));
            byte[] prk = mac.doFinal(ikm);
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            byte[] okm = new byte[length];
            byte[] block = new byte[0];
            int written = 0;
            for (int counter = 1; written < length; counter++) {
                mac.update(block);
                mac.update(info);
                mac.update((byte) counter);
                block = mac.doFinal();
                int n = Math.min(block.length, length - written);
                System.arraycopy(block, 0, okm, written, n);
                written += n;
            }
            Arrays.fill(prk, (byte) 0);
            return okm;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 不可用", e);
        }
    }

    static byte[] seal(byte[] key, byte[] iv, byte[] plaintext, byte[] aad) {
        try {
            return gcm(Cipher.ENCRYPT_MODE, key, iv, aad).doFinal(plaintext);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM 加密失败", e);
        }
    }

    /** GCM 解密并校验 tag；tag/AAD 不符抛 AEADBadTagException。 */
    static byte[] open(byte[] key, byte[] iv, byte[] ciphertext, byte[] aad) throws GeneralSecurityException {
        return gcm(Cipher.DECRYPT_MODE, key, iv, aad).doFinal(ciphertext);
    }

    /** ECDSA-SHA256 签名，输出 P1363（r||s，64 字节）。 */
    static byte[] sign(PrivateKey key, byte[] message) throws GeneralSecurityException {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(key);
        signer.update(message);
        return derToP1363(signer.sign());
    }

    /** DER SEQUENCE{INTEGER r, INTEGER s} → r||s，各左补零到 32 字节。 */
    static byte[] derToP1363(byte[] der) {
        int[] pos = {0};
        if (der.length < 2 || der[pos[0]++] != 0x30) {
            throw new IllegalArgumentException("not a DER sequence");
        }
        int sequenceLength = readLength(der, pos);
        if (pos[0] + sequenceLength != der.length) {
            throw new IllegalArgumentException("bad DER length");
        }
        byte[] out = new byte[2 * FIELD_BYTES];
        writeFixed(readInteger(der, pos), out, 0);
        writeFixed(readInteger(der, pos), out, FIELD_BYTES);
        if (pos[0] != der.length) {
            throw new IllegalArgumentException("trailing DER bytes");
        }
        return out;
    }

    /**
     * 由私钥推出公钥：ECDH(d, G) 得到 d·G 的 X，按曲线方程开方得到两个候选 Y，用签名验证选出正确的一个。
     */
    static ECPublicKey derivePublic(ECPrivateKey privateKey) throws GeneralSecurityException {
        KeyFactory factory = KeyFactory.getInstance("EC");
        PublicKey generator = factory.generatePublic(new ECPublicKeySpec(P256.getGenerator(), P256));
        BigInteger x = new BigInteger(1, ecdh(privateKey, generator));
        BigInteger rhs = curveRhs(x);
        BigInteger y = rhs.modPow(P.add(BigInteger.ONE).shiftRight(2), P);
        if (!y.multiply(y).mod(P).equals(rhs)) {
            throw new InvalidKeyException("cannot derive public key");
        }
        byte[] probe = "quantum-e2e-v1 key check".getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(probe);
        byte[] signature = signer.sign();
        for (BigInteger candidate : List.of(y, P.subtract(y))) {
            ECPublicKey publicKey = (ECPublicKey) factory.generatePublic(new ECPublicKeySpec(new ECPoint(x, candidate), P256));
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(probe);
            if (verifier.verify(signature)) {
                return publicKey;
            }
        }
        throw new InvalidKeyException("cannot derive public key");
    }

    static boolean isP256(ECParameterSpec params) {
        return params != null
                && P256.getCurve().equals(params.getCurve())
                && P256.getGenerator().equals(params.getGenerator())
                && P256.getOrder().equals(params.getOrder());
    }

    private static Cipher gcm(int mode, byte[] key, byte[] iv, byte[] aad) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher;
    }

    private static BigInteger curveRhs(BigInteger x) {
        return x.pow(3).add(P256.getCurve().getA().multiply(x)).add(P256.getCurve().getB()).mod(P);
    }

    private static int readLength(byte[] der, int[] pos) {
        if (pos[0] >= der.length) {
            throw new IllegalArgumentException("truncated DER");
        }
        int first = der[pos[0]++] & 0xff;
        if (first < 0x80) {
            return first;
        }
        if (first == 0x81 && pos[0] < der.length) {
            return der[pos[0]++] & 0xff;
        }
        throw new IllegalArgumentException("unsupported DER length");
    }

    private static BigInteger readInteger(byte[] der, int[] pos) {
        if (pos[0] >= der.length || der[pos[0]++] != 0x02) {
            throw new IllegalArgumentException("not a DER integer");
        }
        int length = readLength(der, pos);
        if (length == 0 || pos[0] + length > der.length) {
            throw new IllegalArgumentException("bad DER integer");
        }
        BigInteger value = new BigInteger(1, Arrays.copyOfRange(der, pos[0], pos[0] + length));
        pos[0] += length;
        return value;
    }

    private static void writeFixed(BigInteger value, byte[] out, int offset) {
        byte[] raw = value.toByteArray();
        int start = 0;
        while (start < raw.length - 1 && raw[start] == 0) {
            start++;
        }
        int length = raw.length - start;
        if (length > FIELD_BYTES) {
            throw new IllegalArgumentException("value exceeds 32 bytes");
        }
        System.arraycopy(raw, start, out, offset + FIELD_BYTES - length, length);
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("P-256 不可用", e);
        }
    }
}
