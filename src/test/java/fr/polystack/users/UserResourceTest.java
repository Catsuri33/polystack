package fr.polystack.users;

import fr.polystack.TestAccounts;
import fr.polystack.auth.SessionTokens;
import fr.polystack.bootstrap.Accounts;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicy;
import io.fabric8.kubernetes.api.model.rbac.RoleBinding;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kubernetes.client.WithKubernetesTestServer;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@QuarkusTest
@WithKubernetesTestServer
class UserResourceTest {

    @Inject
    KubernetesClient client;

    @Inject
    Accounts accounts;

    private RequestSpecification admin;

    @BeforeEach
    void init() throws Exception {
        accounts.ensureSessionKey();
        TestAccounts.put(client, "admin", "admin", "admin-password");
        admin = given().cookie(SessionTokens.COOKIE, TestAccounts.login("admin", "admin-password"))
                .contentType(ContentType.JSON);
    }

    private Map<String, Object> newUser(String username) {
        return Map.of("username", username, "password", "password-" + username,
                "quota", Map.of("vms", 1, "pods", 5, "cpu", "2", "memory", "2Gi", "storage", "10Gi", "gpus", 0));
    }

    @Test
    void creationProvisionsTheUserSpace() {
        given().spec(admin).body(newUser("alice")).post("/api/admin/users")
                .then().statusCode(201)
                .body("namespace", is("pc-alice"))
                .body("quota.memory", is("2Gi"));

        assertNotNull(client.namespaces().withName("pc-alice").get());

        ResourceQuota rq = client.resourceQuotas().inNamespace("pc-alice").withName("polystack-quota").get();
        assertEquals("1", rq.getSpec().getHard().get("count/virtualmachines.kubevirt.io").toString());
        assertEquals("0", rq.getSpec().getHard().get("requests.nvidia.com/gpu").toString());

        RoleBinding rb = client.rbac().roleBindings().inNamespace("pc-alice").withName("polystack-user").get();
        assertEquals("polystack-user", rb.getRoleRef().getName());
        assertEquals("polystack:alice", rb.getSubjects().get(0).getName());

        NetworkPolicy deny = client.network().v1().networkPolicies().inNamespace("pc-alice").withName("polystack-default-deny").get();
        assertEquals(java.util.List.of("Ingress"), deny.getSpec().getPolicyTypes());

        // The VM's ServiceAccounts (not the user) need the clone permission on images.
        RoleBinding clone = client.rbac().roleBindings().inNamespace("polystack-images")
                .withName("polystack-image-cloner-alice").get();
        assertEquals("polystack-image-cloner", clone.getRoleRef().getName());
        assertEquals("system:serviceaccounts:pc-alice", clone.getSubjects().get(0).getName());


        given().spec(admin).get("/api/admin/users").then().statusCode(200)
                .body("username", hasItem("alice"));

        // The user can sign in and see their quota.
        given().cookie(SessionTokens.COOKIE, TestAccounts.login("alice", "password-alice"))
                .get("/api/me/quota").then().statusCode(200)
                .body("namespace", is("pc-alice"))
                .body("quota.vms", is(1));
    }

    @Test
    void duplicateAndInvalidInput() {
        given().spec(admin).body(newUser("bob")).post("/api/admin/users").then().statusCode(201);
        given().spec(admin).body(newUser("bob")).post("/api/admin/users")
                .then().statusCode(409).body("message", containsString("already exists"));
        given().spec(admin).body(newUser("admin")).post("/api/admin/users").then().statusCode(409);
        given().spec(admin).body(newUser("Not_Valid")).post("/api/admin/users").then().statusCode(400);
        given().spec(admin).body(Map.of("username", "carol", "password", "short")).post("/api/admin/users")
                .then().statusCode(400).body("message", containsString("at least 8 characters"));
        given().spec(admin).body(Map.of("username", "dave", "password", "password-dave",
                        "quota", Map.of("vms", 1, "pods", 5, "cpu", "lots", "memory", "2Gi", "storage", "10Gi", "gpus", 0)))
                .post("/api/admin/users").then().statusCode(400).body("message", containsString("CPU"));
    }

    @Test
    void quotaUpdateAndDeletion() {
        given().spec(admin).body(newUser("erin")).post("/api/admin/users").then().statusCode(201);
        given().spec(admin).body(Map.of("vms", 3, "pods", 10, "cpu", "4", "memory", "4Gi", "storage", "20Gi", "gpus", 1))
                .put("/api/admin/users/erin/quota").then().statusCode(200).body("quota.vms", is(3));
        assertEquals("1", client.resourceQuotas().inNamespace("pc-erin").withName("polystack-quota").get()
                .getSpec().getHard().get("requests.nvidia.com/gpu").toString());

        given().spec(admin).delete("/api/admin/users/erin").then().statusCode(204);
        assertNull(client.secrets().inNamespace("polystack").withName("account-erin").get());
        assertNull(client.rbac().roleBindings().inNamespace("polystack-images").withName("polystack-image-cloner-erin").get());
        given().spec(admin).delete("/api/admin/users/admin").then().statusCode(404);
    }

    @Test
    void userCannotAccessAdministration() {
        given().spec(admin).body(newUser("frank")).post("/api/admin/users").then().statusCode(201);
        String frank = TestAccounts.login("frank", "password-frank");
        given().cookie(SessionTokens.COOKIE, frank).get("/api/admin/users").then().statusCode(403);
        given().cookie(SessionTokens.COOKIE, frank).contentType(ContentType.JSON).body(newUser("mallory"))
                .post("/api/admin/users").then().statusCode(403);
        given().get("/api/admin/users").then().statusCode(401);
    }
}
