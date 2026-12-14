package fr.polystack.bootstrap;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Les manifestes embarqués se lisent sans cluster : une faute de YAML casse le build, pas l'install. */
class ManifestsTest {

    private static KubernetesClient client;

    @BeforeAll
    static void init() {
        client = new KubernetesClientBuilder().build();
    }

    @AfterAll
    static void close() {
        client.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "01-local-path-storage.yaml", "02-kubevirt-operator.yaml", "03-kubevirt-cr.yaml",
            "04-cdi-operator.yaml", "05-cdi-cr.yaml", "10-catalogue.yaml"})
    void chaqueManifesteSeCharge(String file) {
        List<HasMetadata> items = Bootstrap.load(client, file);
        assertFalse(items.isEmpty(), file + " est vide");
        items.forEach(i -> assertNotNull(i.getMetadata().getName(), file + " : ressource sans nom"));
    }

    @ParameterizedTest
    @ValueSource(strings = "10-catalogue.yaml")
    void leCatalogueEstEtiquete(String file) {
        for (HasMetadata item : Bootstrap.load(client, file)) {
            assertEquals("polystack", item.getMetadata().getLabels().get("app.kubernetes.io/part-of"),
                    item.getKind() + "/" + item.getMetadata().getName());
        }
    }
}
