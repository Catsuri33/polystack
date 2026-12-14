package fr.polystack.auth;

import fr.polystack.bootstrap.Accounts;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.quarkus.elytron.security.common.BcryptUtil;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.wildfly.security.password.Password;
import org.wildfly.security.password.PasswordFactory;
import org.wildfly.security.password.WildFlyElytronPasswordProvider;
import org.wildfly.security.password.interfaces.BCryptPassword;
import org.wildfly.security.password.util.ModularCrypt;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Lit les comptes dans Kubernetes (Secrets account-&lt;nom&gt; du namespace polystack)
 * à chaque demande : aucune copie gardée ailleurs.
 */
@ApplicationScoped
public class AccountStore {

    /** Un identifiant devient un nom de namespace (pc-&lt;nom&gt;) : on s'en tient au format DNS. */
    public static final Pattern USERNAME = Pattern.compile("[a-z]([a-z0-9-]{0,28}[a-z0-9])?");

    private static final WildFlyElytronPasswordProvider PROVIDER = new WildFlyElytronPasswordProvider();
    /** Hash factice : un identifiant inconnu coûte autant qu'un mauvais mot de passe. */
    private static final String DUMMY_HASH = BcryptUtil.bcryptHash("polystack-dummy");

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polystack.namespace")
    String namespace;

    public Optional<Account> find(String username) {
        return secret(username).map(AccountStore::toAccount);
    }

    /** @return le compte si le mot de passe est bon, sinon vide. */
    public Optional<Account> authenticate(String username, String password) {
        Optional<Secret> secret = secret(username);
        String hash = secret.map(s -> decode(s, "passwordHash")).orElse(DUMMY_HASH);
        boolean ok = verify(hash, password);
        return ok ? secret.map(AccountStore::toAccount) : Optional.empty();
    }

    /** Crée un compte utilisateur. @return false s'il existe déjà. */
    public boolean create(String username, String password) {
        Secret secret = new SecretBuilder()
                .withNewMetadata().withName(Accounts.accountSecretName(username)).withNamespace(namespace)
                .addToLabels(Accounts.LABEL_PART_OF, "polystack")
                .addToLabels(Accounts.LABEL_ACCOUNT, username)
                .addToLabels(Accounts.LABEL_ROLE, Account.ROLE_USER)
                .endMetadata()
                .addToData("passwordHash", Base64.getEncoder().encodeToString(
                        BcryptUtil.bcryptHash(password).getBytes(StandardCharsets.UTF_8)))
                .build();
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

    public void delete(String username) {
        client.secrets().inNamespace(namespace).withName(Accounts.accountSecretName(username)).delete();
    }

    /** Comptes utilisateurs (hors administrateurs), triés par nom. */
    public List<Account> users() {
        return client.secrets().inNamespace(namespace)
                .withLabel(Accounts.LABEL_ROLE, Account.ROLE_USER)
                .list().getItems().stream()
                .map(AccountStore::toAccount)
                .sorted(Comparator.comparing(Account::username))
                .toList();
    }

    private Optional<Secret> secret(String username) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            return Optional.empty();
        }
        return Optional.ofNullable(client.secrets().inNamespace(namespace)
                .withName(Accounts.accountSecretName(username)).get());
    }

    private static Account toAccount(Secret s) {
        var labels = s.getMetadata().getLabels();
        String role = Account.ROLE_ADMIN.equals(labels.get(Accounts.LABEL_ROLE)) ? Account.ROLE_ADMIN : Account.ROLE_USER;
        return new Account(labels.get(Accounts.LABEL_ACCOUNT), role);
    }

    private static String decode(Secret s, String key) {
        String value = s.getData() == null ? null : s.getData().get(key);
        return value == null ? DUMMY_HASH : new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static boolean verify(String hash, String password) {
        if (password == null) {
            return false;
        }
        try {
            PasswordFactory factory = PasswordFactory.getInstance(BCryptPassword.ALGORITHM_BCRYPT, PROVIDER);
            Password stored = factory.translate(ModularCrypt.decode(hash));
            return factory.verify(stored, password.toCharArray());
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }
}
