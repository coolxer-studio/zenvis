package com.coolxer.plugin.node.manager.util;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.EdECPrivateKeySpec;
import java.security.spec.NamedParameterSpec;
import java.util.Base64;
import java.util.HexFormat;

public final class Ed25519Keys {

    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger D = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger BASE_X = new BigInteger(
            "15112221349535400772501151409588531511454012693041857206046113283949847762202");
    private static final BigInteger BASE_Y = new BigInteger(
            "46316835694926478169428394003475163141307993866256225615783033603165251855960");

    private final byte[] seed;
    private final byte[] publicKey;

    private Ed25519Keys(byte[] seed, byte[] publicKey) {
        this.seed = seed;
        this.publicKey = publicKey;
    }

    public static Ed25519Keys fromSeedBase64(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("签名密钥种子必须是 Base64");
        }
        if (raw.length == 64) {
            byte[] seed = new byte[32];
            byte[] pub = new byte[32];
            System.arraycopy(raw, 0, seed, 0, 32);
            System.arraycopy(raw, 32, pub, 0, 32);
            return new Ed25519Keys(seed, pub);
        }
        if (raw.length != 32) {
            throw new IllegalStateException("签名密钥种子必须是 32 字节种子或 64 字节私钥");
        }
        return new Ed25519Keys(raw, derivePublicKey(raw));
    }

    public byte[] sign(String canonical) {
        try {
            PrivateKey privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(
                    new EdECPrivateKeySpec(NamedParameterSpec.ED25519, seed));
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(privateKey);
            signature.update(canonical.getBytes(StandardCharsets.UTF_8));
            return signature.sign();
        } catch (Exception exception) {
            throw new IllegalStateException("Ed25519 签名失败", exception);
        }
    }

    public String seedBase64() {
        return Base64.getEncoder().encodeToString(seed);
    }

    public String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(publicKey);
    }

    public String keyId() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey);
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算 key id", exception);
        }
    }

    static byte[] derivePublicKey(byte[] seed) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-512").digest(seed);
            hash[0] &= (byte) 248;
            hash[31] &= (byte) 127;
            hash[31] |= (byte) 64;
            byte[] scalarLittleEndian = new byte[32];
            for (int i = 0; i < 32; i++) {
                scalarLittleEndian[i] = hash[31 - i];
            }
            BigInteger scalar = new BigInteger(1, scalarLittleEndian);
            BigInteger[] point = scalarMultiply(scalar, new BigInteger[]{BASE_X, BASE_Y});
            return encodePoint(point[0], point[1]);
        } catch (Exception exception) {
            throw new IllegalStateException("无法从种子推导 Ed25519 公钥", exception);
        }
    }

    private static BigInteger[] scalarMultiply(BigInteger scalar, BigInteger[] point) {
        BigInteger[] result = {BigInteger.ZERO, BigInteger.ONE};
        BigInteger[] addend = point;
        for (int bit = scalar.bitLength() - 1; bit >= 0; bit--) {
            result = add(result, result);
            if (scalar.testBit(bit)) {
                result = add(result, addend);
            }
        }
        return result;
    }

    private static BigInteger[] add(BigInteger[] left, BigInteger[] right) {
        BigInteger x1 = left[0];
        BigInteger y1 = left[1];
        BigInteger x2 = right[0];
        BigInteger y2 = right[1];
        BigInteger dProduct = D.multiply(x1).multiply(x2).multiply(y1).multiply(y2).mod(P);
        BigInteger xNumerator = x1.multiply(y2).add(x2.multiply(y1)).mod(P);
        BigInteger yNumerator = y1.multiply(y2).add(x1.multiply(x2)).mod(P);
        BigInteger xDenominator = BigInteger.ONE.add(dProduct).mod(P);
        BigInteger yDenominator = BigInteger.ONE.subtract(dProduct).mod(P);
        return new BigInteger[]{
                xNumerator.multiply(xDenominator.modInverse(P)).mod(P),
                yNumerator.multiply(yDenominator.modInverse(P)).mod(P)
        };
    }

    private static byte[] encodePoint(BigInteger x, BigInteger y) {
        byte[] result = toLittleEndian(y, 32);
        if (x.testBit(0)) {
            result[31] |= (byte) 0x80;
        }
        return result;
    }

    private static byte[] toLittleEndian(BigInteger value, int length) {
        byte[] big = value.toByteArray();
        byte[] result = new byte[length];
        int copy = Math.min(big.length, length);
        for (int i = 0; i < copy; i++) {
            result[i] = big[big.length - 1 - i];
        }
        return result;
    }
}
