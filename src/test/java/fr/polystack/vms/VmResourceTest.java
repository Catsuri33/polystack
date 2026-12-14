package fr.polystack.vms;

import fr.polystack.TestAccounts;
import fr.polystack.auth.SessionTokens;
import fr.polystack.bootstrap.Accounts;
import fr.polystack.k8s.KubeVirt;
import fr.polystack.users.Quota;
import fr.polystack.users.UserProvisioner;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import io.fabric8.kubernetes.client.dsl.base.ResourceDefinitionContext;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kubernetes.client.WithKubernetesTestServer;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithKubernetesTestServer
class VmResourceTest {

    static final String KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJ0yVb8c8Q1hO0lJ8xWqK1v0Yt3l6sYJ5cBn2sTq3x9P alice@laptop";

    @Inject
    KubernetesClient client;

    @Inject
    Accounts accounts;

    @Inject
    UserProvisioner provisioner;

    private RequestSpecification alice;

    @BeforeEach
    void init() throws Exception {
        accounts.ensureSessionKey();
        put(KubeVirt.CLUSTER_INSTANCETYPE, null, "pc.small",
                Map.of("polystack.io/flavor", "true"), Map.of(), Map.of("cpu", Map.of("guest", 1), "memory", Map.of("guest", "1Gi")), null);
        put(KubeVirt.DATA_SOURCE, KubeVirt.IMAGES_NAMESPACE, "debian-13", Map.of("polystack.io/image", "true"),
                Map.of("polystack.io/display-name", "Debian 13", "polystack.io/ssh-user", "debian"), Map.of(),
                Map.of("conditions", List.of(Map.of("type", "Ready", "status", "True"))));
        put(KubeVirt.DATA_SOURCE, KubeVirt.IMAGES_NAMESPACE, "en-import", Map.of("polystack.io/image", "true"),
                Map.of(), Map.of(), Map.of("conditions", List.of(Map.of("type", "Ready", "status", "False"))));

        KubeVirt.of(client, KubeVirt.VM).inNamespace("pc-alice").delete();
        provisioner.provision("alice", new Quota(2, 10, "4", "4Gi", "20Gi", 0));
        TestAccounts.put(client, "alice", "user", "alice-password");
        alice = given().cookie(SessionTokens.COOKIE, TestAccounts.login("alice", "alice-password")).contentType(ContentType.JSON);
    }

    private void put(ResourceDefinitionContext ctx, String ns, String name, Map<String, String> labels,
                     Map<String, String> annotations, Map<String, Object> spec, Map<String, Object> status) {
        var r = new GenericKubernetesResource();
        r.setApiVersion(ctx.getGroup() + "/" + ctx.getVersion());
        r.setKind(ctx.getKind());
        r.setMetadata(new ObjectMetaBuilder().withName(name).withNamespace(ns).withLabels(labels).withAnnotations(annotations).build());
        r.setAdditionalProperty("spec", spec);
        if (status != null) {
            r.setAdditionalProperty("status", status);
        }
        var op = KubeVirt.of(client, ctx);
        (ns == null ? op.resource(r) : op.inNamespace(ns).resource(r)).createOr(NonDeletingOperation::update);
    }

    private Map<String, Object> vm(String name, String image) {
        return Map.of("name", name, "image", image, "flavor", "pc.small", "sshKey", KEY);
    }

    private GenericKubernetesResource getVm(String name) {
        return KubeVirt.of(client, KubeVirt.VM).inNamespace("pc-alice").withName(name).get();
    }

    @Test
    void catalogue() {
        given().spec(alice).get("/api/images").then().statusCode(200)
                .body("name", hasItems("debian-13", "en-import"))
                .body("find { it.name == 'debian-13' }.sshUser", is("debian"))
                .body("find { it.name == 'en-import' }.ready", is(false));
        given().spec(alice).get("/api/flavors").then().statusCode(200)
                .body("[0].name", is("pc.small")).body("[0].memory", is("1Gi"));
    }

    @Test
    void creationDUneVm() {
        given().spec(alice).body(vm("web", "debian-13")).post("/api/vms")
                .then().statusCode(201).body("name", is("web")).body("flavor", is("pc.small"));

        GenericKubernetesResource vm = getVm("web");
        assertEquals("pc.small", vm.get("spec", "instancetype", "name"));
        assertEquals("debian-13", vm.get("spec", "dataVolumeTemplates", 0, "spec", "sourceRef", "name"));
        String userData = (String) vm.get("spec", "template", "spec", "volumes", 1, "cloudInitNoCloud", "userData");
        assertTrue(userData.contains("\"" + KEY + "\""), userData);

        given().spec(alice).get("/api/vms").then().statusCode(200).body("name", hasItems("web"));
    }

    @Test
    void saisiesInvalides() {
        given().spec(alice).body(vm("Pas_Valide", "debian-13")).post("/api/vms").then().statusCode(400);
        given().spec(alice).body(Map.of("name", "a", "image", "debian-13", "flavor", "pc.small",
                        "sshKey", "ssh-ed25519 AAAA\n#cloud-config\nruncmd: [rm -rf /]"))
                .post("/api/vms").then().statusCode(400).body("message", containsString("Clé SSH"));
        given().spec(alice).body(vm("b", "inconnue")).post("/api/vms").then().statusCode(400);
        given().spec(alice).body(vm("c", "en-import")).post("/api/vms")
                .then().statusCode(409).body("message", containsString("en cours d'import"));
        given().spec(alice).body(Map.of("name", "d", "image", "debian-13", "flavor", "pc.huge", "sshKey", KEY))
                .post("/api/vms").then().statusCode(400).body("message", containsString("Gabarit"));
        given().spec(alice).body(vm("e", "debian-13")).post("/api/vms").then().statusCode(201);
        given().spec(alice).body(vm("e", "debian-13")).post("/api/vms").then().statusCode(409);
    }

    @Test
    void quotaDeVmEtDeMemoire() {
        given().spec(alice).body(vm("un", "debian-13")).post("/api/vms").then().statusCode(201);
        given().spec(alice).body(vm("deux", "debian-13")).post("/api/vms").then().statusCode(201);
        given().spec(alice).body(vm("trois", "debian-13")).post("/api/vms")
                .then().statusCode(403).body("message", containsString("Quota de VM atteint"));

        KubeVirt.of(client, KubeVirt.VM).inNamespace("pc-alice").delete();
        provisioner.updateQuota("alice", new Quota(2, 10, "4", "1Gi", "20Gi", 0));
        given().spec(alice).body(vm("gros", "debian-13")).post("/api/vms")
                .then().statusCode(403).body("message", containsString("Quota mémoire insuffisant"));
    }

    @Test
    void cycleDeVie() {
        given().spec(alice).body(vm("cycle", "debian-13")).post("/api/vms").then().statusCode(201);

        given().spec(alice).post("/api/vms/cycle/stop").then().statusCode(204);
        assertEquals("Halted", getVm("cycle").get("spec", "runStrategy"));
        given().spec(alice).post("/api/vms/cycle/start").then().statusCode(204);
        assertEquals("Always", getVm("cycle").get("spec", "runStrategy"));

        // Pas d'instance en cours (le faux apiserver n'a pas KubeVirt) : redémarrer est refusé clairement.
        given().spec(alice).post("/api/vms/cycle/restart").then().statusCode(409);

        given().spec(alice).delete("/api/vms/cycle").then().statusCode(204);
        assertNull(getVm("cycle"));
        given().spec(alice).post("/api/vms/cycle/start").then().statusCode(404);
    }

    @Test
    void reserveAuxUtilisateurs() {
        given().get("/api/vms").then().statusCode(401);
    }
}
