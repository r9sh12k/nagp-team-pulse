package com.teampulse.identity.infrastructure.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.ParseException;
import java.util.UUID;

/**
 * Token-signing keys (RS256) with rotation support (Backend.md §9.1): the JWK set from Secrets Manager
 * may contain several keys. All are published in the JWKS so tokens signed by a previous key stay valid
 * until they expire; only {@code activeKeyId} signs new tokens.
 */
public final class SigningKeys {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

    private final JWKSet keys;
    private final String activeKeyId;

    private SigningKeys(JWKSet keys, String activeKeyId) {
        this.keys = keys;
        this.activeKeyId = activeKeyId;
    }

    /**
     * Loads keys from configuration.
     *
     * @throws IllegalStateException if keys are missing (and ephemeral keys are not allowed), unparsable,
     *                               or the active key is not part of the set
     */
    public static SigningKeys load(AuthProperties properties) {
        if (properties.signingKeys() == null || properties.signingKeys().isBlank()) {
            if (!properties.allowEphemeralKeys()) {
                throw new IllegalStateException("teampulse.auth.signing-keys is required outside local development");
            }
            log.warn("Using an EPHEMERAL signing key: tokens become invalid on restart (local development only)");
            RSAKey key = generate();
            return new SigningKeys(new JWKSet(key), key.getKeyID());
        }
        try {
            JWKSet set = JWKSet.parse(properties.signingKeys());
            String active = properties.activeKeyId() != null ? properties.activeKeyId() : set.getKeys().getFirst().getKeyID();
            JWK activeKey = set.getKeyByKeyId(active);
            if (activeKey == null || !activeKey.isPrivate()) {
                throw new IllegalStateException("Active signing key '" + active + "' is missing or has no private part");
            }
            log.info("Loaded {} signing keys; active kid={}", set.getKeys().size(), active);
            return new SigningKeys(set, active);
        } catch (ParseException ex) {
            throw new IllegalStateException("teampulse.auth.signing-keys is not a valid JWK set", ex);
        }
    }

    public JWKSet keys() {
        return keys;
    }

    public String activeKeyId() {
        return activeKeyId;
    }

    private static RSAKey generate() {
        try {
            return new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("ephemeral-" + UUID.randomUUID()).generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Could not generate an RSA key", ex);
        }
    }
}
