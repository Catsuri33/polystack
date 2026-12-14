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
 * Jetons de session signés (JWT RS256). La paire de clés vit dans le Secret
 * polystack-session-key, partagé par tous les réplicas : une session ouverte sur un pod
 * est valide sur les autres, et survit au redémarrage de l'API.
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

    /** Clés lues une fois : elles ne changent jamais (créées seulement si absentes). */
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

    /** @return le compte porté par le jeton, ou vide si le jeton est invalide ou expiré. */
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
                throw new NotReadyException("Clé de session absente : l'installation n'est pas terminée.");
            }
            try {
                KeyFactory rsa = KeyFactory.getInstance("RSA");
                privateKey = rsa.generatePrivate(new PKCS8EncodedKeySpec(der(secret, "private.pem")));
                publicKey = rsa.generatePublic(new X509EncodedKeySpec(der(secret, "public.pem")));
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Clé de session illisible", e);
            }
        }
    }

    private static byte[] der(Secret secret, String key) {
        String pem = new String(Base64.getDecoder().decode(secret.getData().get(key)), StandardCharsets.UTF_8);
        String body = pem.replaceAll("-----(BEGIN|END) [A-Z ]+-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }

    /** L'installation n'est pas finie : l'API répond 503. */
    public static class NotReadyException extends RuntimeException {
        public NotReadyException(String message) {
            super(message);
        }
    }
}
