package fr.polystack.bootstrap;

import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/**
 * PolyStack technical data, stored in Secrets of the polystack namespace:
 * accounts (bcrypt hash) and the session signing key.
 * Everything is created only if absent: a 409 conflict means another replica already did it.
 */
@ApplicationScoped
public class Accounts {

    public static final String ADMIN = "admin";
    public static final String INITIAL_ADMIN_SECRET = "polystack-initial-admin";
    public static final String SESSION_KEY_SECRET = "polystack-session-key";
    public static final String LABEL_PART_OF = "app.kubernetes.io/part-of";
    public static final String LABEL_ACCOUNT = "polystack.io/account";
    public static final String LABEL_ROLE = "polystack.io/role";

    private static final SecureRandom RANDOM = new SecureRandom();

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polystack.namespace")
    String namespace;

    public static String accountSecretName(String username) {
        return "account-" + username;
    }

    /** RSA key pair that signs and verifies session tokens, shared by all replicas. */
    public void ensureSessionKey() throws NoSuchAlgorithmException {
        if (secret(SESSION_KEY_SECRET) != null) {
            return;
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        createIfAbsent(new SecretBuilder()
                .withNewMetadata().withName(SESSION_KEY_SECRET).withNamespace(namespace)
                .addToLabels(LABEL_PART_OF, "polystack").endMetadata()
                .addToData("private.pem", b64(pem("PRIVATE KEY", pair.getPrivate().getEncoded())))
                .addToData("public.pem", b64(pem("PUBLIC KEY", pair.getPublic().getEncoded())))
                .build());
    }

    /**
     * Creates the admin account with a random password, readable in the
     * polystack-initial-admin Secret (as Argo CD does).
     */
    public void ensureAdmin() {
        if (secret(accountSecretName(ADMIN)) != null) {
            return;
        }
        String password = initialAdminPassword();
        createIfAbsent(new SecretBuilder()
                .withNewMetadata().withName(accountSecretName(ADMIN)).withNamespace(namespace)
                .addToLabels(LABEL_PART_OF, "polystack")
                .addToLabels(LABEL_ACCOUNT, ADMIN)
                .addToLabels(LABEL_ROLE, "admin")
                .endMetadata()
                .addToData("passwordHash", b64(BcryptUtil.bcryptHash(password)))
                .build());
        Log.infof("Administrator account created. Password: kubectl -n %s get secret %s -o jsonpath='{.data.password}' | base64 -d",
                namespace, INITIAL_ADMIN_SECRET);
    }

    /** Initial password: the one already stored, otherwise a new one. */
    private String initialAdminPassword() {
        Secret existing = secret(INITIAL_ADMIN_SECRET);
        if (existing == null) {
            String generated = randomPassword();
            boolean created = createIfAbsent(new SecretBuilder()
                    .withNewMetadata().withName(INITIAL_ADMIN_SECRET).withNamespace(namespace)
                    .addToLabels(LABEL_PART_OF, "polystack").endMetadata()
                    .addToData("username", b64(ADMIN))
                    .addToData("password", b64(generated))
                    .build());
            if (created) {
                return generated;
            }
            existing = secret(INITIAL_ADMIN_SECRET);
        }
        Map<String, String> data = existing.getData();
        return new String(Base64.getDecoder().decode(data.get("password")), StandardCharsets.UTF_8);
    }

    private Secret secret(String name) {
        return client.secrets().inNamespace(namespace).withName(name).get();
    }

    /** @return true if the Secret was created, false if it already existed. */
    private boolean createIfAbsent(Secret secret) {
        try {
            client.secrets().inNamespace(namespace).resource(secret).create();
            return true;
        } catch (KubernetesClientException e) {
            if (e.getCode() == 409) {
                return false;
            }
            throw e;
        }
    }

    private static String b64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String randomPassword() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}
