package fr.polystack.catalog;

import fr.polystack.k8s.KubeVirt;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.client.KubernetesClient;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Images (DataSource CDI) et gabarits (VirtualMachineClusterInstancetype), relus dans Kubernetes. */
@ApplicationScoped
public class Catalog {

    public record Image(String name, String displayName, String sshUser, boolean ready) {}

    public record Flavor(String name, int cpu, String memory) {

        public Quantity memoryQuantity() {
            return new Quantity(memory);
        }
    }

    public List<Image> images(KubernetesClient client) {
        return KubeVirt.of(client, KubeVirt.DATA_SOURCE).inNamespace(KubeVirt.IMAGES_NAMESPACE)
                .withLabel("polystack.io/image", "true").list().getItems().stream()
                .map(Catalog::image)
                .sorted(Comparator.comparing(Image::displayName))
                .toList();
    }

    public Optional<Image> image(KubernetesClient client, String name) {
        return Optional.ofNullable(KubeVirt.of(client, KubeVirt.DATA_SOURCE).inNamespace(KubeVirt.IMAGES_NAMESPACE)
                .withName(name).get()).map(Catalog::image);
    }

    public List<Flavor> flavors(KubernetesClient client) {
        return KubeVirt.of(client, KubeVirt.CLUSTER_INSTANCETYPE)
                .withLabel("polystack.io/flavor", "true").list().getItems().stream()
                .map(Catalog::flavor)
                .sorted(Comparator.comparing(Flavor::cpu).thenComparing(f -> f.memoryQuantity().getNumericalAmount()))
                .toList();
    }

    public Optional<Flavor> flavor(KubernetesClient client, String name) {
        return Optional.ofNullable(KubeVirt.of(client, KubeVirt.CLUSTER_INSTANCETYPE).withName(name).get()).map(Catalog::flavor);
    }

    private static Image image(GenericKubernetesResource ds) {
        Map<String, String> annotations = ds.getMetadata().getAnnotations() == null ? Map.of() : ds.getMetadata().getAnnotations();
        return new Image(ds.getMetadata().getName(),
                annotations.getOrDefault("polystack.io/display-name", ds.getMetadata().getName()),
                annotations.get("polystack.io/ssh-user"),
                Conditions.isTrue(ds, "Ready"));
    }

    private static Flavor flavor(GenericKubernetesResource it) {
        Object cpu = it.get("spec", "cpu", "guest");
        Object memory = it.get("spec", "memory", "guest");
        return new Flavor(it.getMetadata().getName(),
                cpu instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(cpu)),
                String.valueOf(memory));
    }
}
