package com.coolxer.plugin.node.manager.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.EdECPublicKeySpec;
import java.security.spec.NamedParameterSpec;
import java.util.Base64;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Ed25519KeysTest {

    @Test
    void derivesRfc8032PublicKeyFromSeed() {
        byte[] seed = HexFormat.of().parseHex(
                "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60");
        Ed25519Keys keys = Ed25519Keys.fromSeedBase64(Base64.getEncoder().encodeToString(seed));
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
                HexFormat.of().formatHex(Base64.getDecoder().decode(keys.publicKeyBase64())));
    }

    @Test
    void seedBase64RoundTrips() {
        byte[] seed = new byte[32];
        for (int i = 0; i < seed.length; i++) {
            seed[i] = (byte) i;
        }
        String encoded = Base64.getEncoder().encodeToString(seed);
        Ed25519Keys keys = Ed25519Keys.fromSeedBase64(encoded);
        assertEquals(encoded, keys.seedBase64());
    }

    @Test
    void signsWithDerivedPublicKey() throws Exception {
        byte[] seed = new byte[32];
        for (int i = 0; i < seed.length; i++) {
            seed[i] = (byte) i;
        }
        Ed25519Keys keys = Ed25519Keys.fromSeedBase64(Base64.getEncoder().encodeToString(seed));
        byte[] signature = keys.sign("payload");
        byte[] publicBytes = Base64.getDecoder().decode(keys.publicKeyBase64());
        PublicKey publicKey = KeyFactory.getInstance("Ed25519").generatePublic(
                new EdECPublicKeySpec(NamedParameterSpec.ED25519,
                        new java.security.spec.EdECPoint((publicBytes[31] & 0x80) != 0,
                                littleEndianToBigInteger(publicBytes))));
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey);
        verifier.update("payload".getBytes(StandardCharsets.UTF_8));
        assertTrue(verifier.verify(signature));
        assertEquals(16, keys.keyId().length());
    }

    private java.math.BigInteger littleEndianToBigInteger(byte[] value) {
        byte[] reversed = new byte[value.length];
        for (int i = 0; i < value.length; i++) {
            reversed[i] = value[value.length - 1 - i];
        }
        reversed[0] &= 0x7f;
        return new java.math.BigInteger(1, reversed);
    }
}
