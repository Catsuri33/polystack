package fr.polycloud.bootstrap;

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
 * Données techniques de PolyCloud, stockées dans des Secrets du namespace polycloud :
 * comptes (hash bcrypt) et clé de signature des sessions.
 * Tout est créé seulement si absent : un conflit 409 veut dire qu'un autre réplica l'a déjà fait.
 */
@ApplicationScoped
public class Accounts {

    public static final String ADMIN = "admin";
    public static final String INITIAL_ADMIN_SECRET = "polycloud-initial-admin";
    public static final String SESSION_KEY_SECRET = "polycloud-session-key";
    public static final String LABEL_PART_OF = "app.kubernetes.io/part-of";
    public static final String LABEL_ACCOUNT = "polycloud.io/account";
    public static final String LABEL_ROLE = "polycloud.io/role";

    private static final SecureRandom RANDOM = new SecureRandom();

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polycloud.namespace")
    String namespace;

    public static String accountSecretName(String username) {
        return "account-" + username;
    }

    /** Paire RSA qui signe et vérifie les jetons de session, partagée par tous les réplicas. */
    public void ensureSessionKey() throws NoSuchAlgorithmException {
        if (secret(SESSION_KEY_SECRET) != null) {
            return;
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        createIfAbsent(new SecretBuilder()
                .withNewMetadata().withName(SESSION_KEY_SECRET).withNamespace(namespace)
                .addToLabels(LABEL_PART_OF, "polycloud").endMetadata()
                .addToData("private.pem", b64(pem("PRIVATE KEY", pair.getPrivate().getEncoded())))
                .addToData("public.pem", b64(pem("PUBLIC KEY", pair.getPublic().getEncoded())))
                .build());
    }

    /**
     * Crée le compte admin avec un mot de passe aléatoire, lisible une fois dans
     * le Secret polycloud-initial-admin (comme le fait Argo CD).
     */
    public void ensureAdmin() {
        if (secret(accountSecretName(ADMIN)) != null) {
            return;
        }
        String password = initialAdminPassword();
        createIfAbsent(new SecretBuilder()
                .withNewMetadata().withName(accountSecretName(ADMIN)).withNamespace(namespace)
                .addToLabels(LABEL_PART_OF, "polycloud")
                .addToLabels(LABEL_ACCOUNT, ADMIN)
                .addToLabels(LABEL_ROLE, "admin")
                .endMetadata()
                .addToData("passwordHash", b64(BcryptUtil.bcryptHash(password)))
                .build());
        Log.infof("Compte administrateur créé. Mot de passe : kubectl -n %s get secret %s -o jsonpath='{.data.password}' | base64 -d",
                namespace, INITIAL_ADMIN_SECRET);
    }

    /** Mot de passe initial : celui déjà enregistré, sinon un nouveau. */
    private String initialAdminPassword() {
        Secret existing = secret(INITIAL_ADMIN_SECRET);
        if (existing == null) {
            String generated = randomPassword();
            boolean created = createIfAbsent(new SecretBuilder()
                    .withNewMetadata().withName(INITIAL_ADMIN_SECRET).withNamespace(namespace)
                    .addToLabels(LABEL_PART_OF, "polycloud").endMetadata()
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

    /** @return true si le Secret a été créé, false s'il existait déjà. */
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
