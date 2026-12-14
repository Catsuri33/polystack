package fr.polycloud.auth;

import fr.polycloud.bootstrap.Accounts;
import io.fabric8.kubernetes.api.model.SecretBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kubernetes.client.WithKubernetesTestServer;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

@QuarkusTest
@WithKubernetesTestServer
class AuthResourceTest {

    @Inject
    KubernetesClient client;

    @Inject
    Accounts accounts;

    @BeforeEach
    void comptes() throws Exception {
        accounts.ensureSessionKey();
        client.secrets().inNamespace("polycloud").resource(new SecretBuilder()
                .withNewMetadata().withName("account-alice").withNamespace("polycloud")
                .addToLabels(Map.of(Accounts.LABEL_ACCOUNT, "alice", Accounts.LABEL_ROLE, "user"))
                .endMetadata()
                .addToData("passwordHash", java.util.Base64.getEncoder().encodeToString(
                        BcryptUtil.bcryptHash("correct-horse").getBytes()))
                .build()).createOr(NonDeletingOperation::update);
    }

    @Test
    void connexionPuisCompteCourant() {
        String cookie = given().contentType(ContentType.JSON)
                .body(Map.of("username", "alice", "password", "correct-horse"))
                .post("/api/auth/login")
                .then().statusCode(200)
                .body("username", is("alice"))
                .body("role", is("user"))
                .header("Set-Cookie", containsString("HttpOnly"))
                .extract().cookie(SessionTokens.COOKIE);

        given().cookie(SessionTokens.COOKIE, cookie)
                .get("/api/auth/me")
                .then().statusCode(200).body("username", is("alice"));
    }

    @Test
    void mauvaisMotDePasse() {
        given().contentType(ContentType.JSON)
                .body(Map.of("username", "alice", "password", "faux"))
                .post("/api/auth/login")
                .then().statusCode(401).body("message", containsString("incorrect"));
    }

    @Test
    void compteInconnuOuIdentifiantInvalide() {
        for (String username : new String[]{"bob", "../etc", "ADMIN"}) {
            given().contentType(ContentType.JSON)
                    .body(Map.of("username", username, "password", "x"))
                    .post("/api/auth/login")
                    .then().statusCode(401);
        }
    }

    @Test
    void sansSessionOuAvecJetonForge() {
        given().get("/api/auth/me").then().statusCode(401);
        given().cookie(SessionTokens.COOKIE, "eyJhbGciOiJub25lIn0.eyJzdWIiOiJhZG1pbiJ9.")
                .get("/api/auth/me").then().statusCode(401);
    }
}
