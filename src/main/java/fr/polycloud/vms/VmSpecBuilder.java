package fr.polycloud.vms;

import fr.polycloud.k8s.Identity;
import fr.polycloud.k8s.KubeVirt;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;

import java.util.List;
import java.util.Map;

/**
 * Construit une VirtualMachine KubeVirt à partir des choix de l'utilisateur.
 * <ul>
 *   <li>gabarit : référence à un VirtualMachineClusterInstancetype (processeur, mémoire) ;</li>
 *   <li>disque : clone de l'image (DataSource de polycloud-images) dans le namespace de l'utilisateur ;</li>
 *   <li>clé SSH : injectée par cloud-init pour l'utilisateur par défaut de l'image ;</li>
 *   <li>réseau : interface masquerade sur le réseau de pods (donc soumise aux NetworkPolicy).</li>
 * </ul>
 */
public final class VmSpecBuilder {

    public static final String DISK_SIZE = "10Gi";
    public static final String LABEL_VM = "polycloud.io/vm";
    public static final String LABEL_IMAGE = "polycloud.io/image";

    private VmSpecBuilder() {
    }

    public static String rootDisk(String vmName) {
        return vmName + "-root";
    }

    public static GenericKubernetesResource build(String username, String name, String image, String flavor, String sshKey) {
        var vm = new GenericKubernetesResource();
        vm.setApiVersion(KubeVirt.VM.getGroup() + "/" + KubeVirt.VM.getVersion());
        vm.setKind(KubeVirt.VM.getKind());
        vm.setMetadata(new ObjectMetaBuilder()
                .withName(name)
                .withNamespace(Identity.namespace(username))
                .addToLabels(Identity.LABEL_PART_OF, "polycloud")
                .addToLabels(LABEL_IMAGE, image)
                .build());
        Map<String, Object> rootDisk = Map.of(
                "metadata", Map.of("name", rootDisk(name)),
                "spec", Map.of(
                        "sourceRef", Map.of("kind", "DataSource", "name", image, "namespace", KubeVirt.IMAGES_NAMESPACE),
                        "storage", Map.of("resources", Map.of("requests", Map.of("storage", DISK_SIZE)))));

        Map<String, Object> devices = Map.of(
                "disks", List.of(
                        Map.of("name", "root", "disk", Map.of("bus", "virtio")),
                        Map.of("name", "cloudinit", "disk", Map.of("bus", "virtio"))),
                "interfaces", List.of(Map.of("name", "default", "masquerade", Map.of())),
                "rng", Map.of());

        Map<String, Object> template = Map.of(
                "metadata", Map.of("labels", Map.of(LABEL_VM, name, Identity.LABEL_PART_OF, "polycloud")),
                "spec", Map.of(
                        "domain", Map.of("devices", devices),
                        "networks", List.of(Map.of("name", "default", "pod", Map.of())),
                        "volumes", List.of(
                                Map.of("name", "root", "dataVolume", Map.of("name", rootDisk(name))),
                                Map.of("name", "cloudinit", "cloudInitNoCloud", Map.of("userData", userData(sshKey))))));

        vm.setAdditionalProperty("spec", Map.of(
                "runStrategy", "Always",
                "instancetype", Map.of("kind", KubeVirt.CLUSTER_INSTANCETYPE.getKind(), "name", flavor),
                "dataVolumeTemplates", List.of(rootDisk),
                "template", template));
        return vm;
    }

    /** La clé est écrite en chaîne JSON, qui est aussi du YAML valide : pas d'injection possible. */
    static String userData(String sshKey) {
        return "#cloud-config\nssh_authorized_keys:\n  - " + jsonString(sshKey.strip()) + "\n";
    }

    static String jsonString(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
