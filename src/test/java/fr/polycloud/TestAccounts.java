package fr.polycloud;

import fr.polycloud.auth.SessionTokens;
import fr.polycloud.bootstrap.Accounts;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import io.quarkus.elytron.security.common.BcryptUtil;
import io.restassured.http.ContentType;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static io.restassured.RestAssured.given;

/** Comptes de test dans le faux apiserver, et connexion. */
public final class TestAccounts {

    private TestAccounts() {
    }

    public static void put(KubernetesClient client, String username, String role, String password) {
        client.secrets().inNamespace("polycloud").resource(new SecretBuilder()
                .withNewMetadata().withName(Accounts.accountSecretName(username)).withNamespace("polycloud")
                .addToLabels(Map.of(Accounts.LABEL_ACCOUNT, username, Accounts.LABEL_ROLE, role))
                .endMetadata()
                .addToData("passwordHash", Base64.getEncoder().encodeToString(
                        BcryptUtil.bcryptHash(password).getBytes(StandardCharsets.UTF_8)))
                .build()).createOr(NonDeletingOperation::update);
    }

    /** @return la valeur du cookie de session. */
    public static String login(String username, String password) {
        return given().contentType(ContentType.JSON)
                .body(Map.of("username", username, "password", password))
                .post("/api/auth/login")
                .then().statusCode(200)
                .extract().cookie(SessionTokens.COOKIE);
    }
}
