package fr.polystack.auth;

import fr.polystack.bootstrap.Accounts;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.smallrye.jwt.build.Jwt;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jose4j.jwa.AlgorithmConstraints;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.MalformedClaimException;
import org.jose4j.jwt.consumer.InvalidJwtException;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Signed session tokens (JWT RS256). The key pair lives in the polystack-session-key
 * Secret, shared by all replicas: a session opened on one pod is valid on the others
 * and survives API restarts.
 */
@ApplicationScoped
public class SessionTokens {

    public static final String COOKIE = "polystack_session";
    public static final Duration LIFETIME = Duration.ofHours(8);
    private static final String ISSUER = "polystack";

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polystack.namespace")
    String namespace;

    /** Keys are read once: they never change (created only if absent). */
    private volatile PrivateKey privateKey;
    private volatile PublicKey publicKey;

    public String issue(Account account) {
        loadKeys();
        return Jwt.issuer(ISSUER)
                .subject(account.username())
                .groups(Set.of(account.role()))
                .expiresIn(LIFETIME)
                .jws().sign(privateKey);
    }

    /** @return the account carried by the token, or empty if the token is invalid or expired. */
    public Optional<Account> verify(String token) {
        loadKeys();
        try {
            JwtClaims claims = new JwtConsumerBuilder()
                    .setExpectedIssuer(ISSUER)
                    .setRequireExpirationTime()
                    .setRequireSubject()
                    .setVerificationKey(publicKey)
                    .setJwsAlgorithmConstraints(AlgorithmConstraints.ConstraintType.PERMIT, "RS256")
                    .build()
                    .processToClaims(token);
            List<String> groups = claims.getStringListClaimValue("groups");
            String role = groups.contains(Account.ROLE_ADMIN) ? Account.ROLE_ADMIN : Account.ROLE_USER;
            return Optional.of(new Account(claims.getSubject(), role));
        } catch (InvalidJwtException | MalformedClaimException e) {
            return Optional.empty();
        }
    }

    private void loadKeys() {
        if (publicKey != null) {
            return;
        }
        synchronized (this) {
            if (publicKey != null) {
                return;
            }
            Secret secret = client.secrets().inNamespace(namespace).withName(Accounts.SESSION_KEY_SECRET).get();
            if (secret == null) {
                throw new NotReadyException("Session key missing: the installation is not finished.");
            }
            try {
                KeyFactory rsa = KeyFactory.getInstance("RSA");
                privateKey = rsa.generatePrivate(new PKCS8EncodedKeySpec(der(secret, "private.pem")));
                publicKey = rsa.generatePublic(new X509EncodedKeySpec(der(secret, "public.pem")));
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Unreadable session key", e);
            }
        }
    }

    private static byte[] der(Secret secret, String key) {
        String pem = new String(Base64.getDecoder().decode(secret.getData().get(key)), StandardCharsets.UTF_8);
        String body = pem.replaceAll("-----(BEGIN|END) [A-Z ]+-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }

    /** The installation is not finished: the API answers 503. */
    public static class NotReadyException extends RuntimeException {
        public NotReadyException(String message) {
            super(message);
        }
    }
}
