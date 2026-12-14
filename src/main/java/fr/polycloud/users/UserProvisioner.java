package fr.polycloud.users;

import fr.polycloud.k8s.Apply;
import fr.polycloud.k8s.Identity;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.LimitRangeBuilder;
import io.fabric8.kubernetes.api.model.NamespaceBuilder;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.fabric8.kubernetes.api.model.ResourceQuotaBuilder;
import io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicyBuilder;
import io.fabric8.kubernetes.api.model.rbac.RoleBindingBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Crée l'espace d'un utilisateur : namespace, quota, droits, isolation réseau.
 * Tout passe par server-side apply : relancer ne duplique rien.
 */
@ApplicationScoped
public class UserProvisioner {

    public static final String QUOTA_NAME = "polycloud-quota";

    @Inject
    KubernetesClient client;

    @Inject
    Apply applier;

    public void provision(String username, Quota quota) {
        String ns = Identity.namespace(username);
        Map<String, String> labels = Map.of(Identity.LABEL_PART_OF, "polycloud", Identity.LABEL_USER, username);

        apply(new NamespaceBuilder()
                .withNewMetadata().withName(ns).withLabels(labels)
                // Les pods virt-launcher de KubeVirt respectent le niveau baseline.
                .addToLabels("pod-security.kubernetes.io/enforce", "baseline")
                .endMetadata().build());

        apply(resourceQuota(username, quota));

        // Requests par défaut : sans elles, un pod sans requests serait refusé par le quota.
        // Pas de limite par défaut : elle s'appliquerait aussi aux VM et les tuerait.
        apply(new LimitRangeBuilder()
                .withNewMetadata().withName("polycloud-defaults").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec().addNewLimit().withType("Container")
                .withDefaultRequest(Map.of("cpu", new Quantity("100m"), "memory", new Quantity("128Mi")))
                .endLimit().endSpec().build());

        // Droits : le ClusterRole polycloud-user, mais seulement dans ce namespace.
        apply(new RoleBindingBuilder()
                .withNewMetadata().withName("polycloud-user").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewRoleRef().withApiGroup("rbac.authorization.k8s.io").withKind("ClusterRole").withName("polycloud-user").endRoleRef()
                .addNewSubject().withApiGroup("rbac.authorization.k8s.io").withKind("User")
                .withName(Identity.kubernetesUser(username)).endSubject()
                .build());

        // Réseau fermé par défaut : seul le trafic interne au namespace entre.
        apply(new NetworkPolicyBuilder()
                .withNewMetadata().withName("polycloud-default-deny").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec()
                .withNewPodSelector().endPodSelector()
                .withPolicyTypes("Ingress")
                .addNewIngress().addNewFrom().withNewPodSelector().endPodSelector().endFrom().endIngress()
                .endSpec().build());

        // Exception : CDI copie le disque d'une image vers ce namespace par le réseau
        // (pod source dans polycloud-images ou cdi, serveur de réception ici).
        apply(new NetworkPolicyBuilder()
                .withNewMetadata().withName("polycloud-allow-cdi").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec()
                .withNewPodSelector().addToMatchLabels("app", "containerized-data-importer").endPodSelector()
                .withPolicyTypes("Ingress")
                .addNewIngress()
                .addNewFrom().withNewNamespaceSelector()
                .addNewMatchExpression().withKey("kubernetes.io/metadata.name").withOperator("In")
                .withValues(List.of("polycloud-images", "cdi")).endMatchExpression()
                .endNamespaceSelector().endFrom()
                .endIngress()
                .endSpec().build());
    }

    public void updateQuota(String username, Quota quota) {
        apply(resourceQuota(username, quota));
    }

    public Optional<ResourceQuota> quota(KubernetesClient as, String username) {
        return Optional.ofNullable(as.resourceQuotas().inNamespace(Identity.namespace(username)).withName(QUOTA_NAME).get());
    }

    /** Supprime le namespace : Kubernetes supprime avec lui les VM, volumes et droits. */
    public void deprovision(String username) {
        client.namespaces().withName(Identity.namespace(username)).delete();
    }

    private ResourceQuota resourceQuota(String username, Quota quota) {
        return new ResourceQuotaBuilder()
                .withNewMetadata().withName(QUOTA_NAME).withNamespace(Identity.namespace(username))
                .addToLabels(Identity.LABEL_PART_OF, "polycloud").addToLabels(Identity.LABEL_USER, username)
                .endMetadata()
                .withNewSpec().withHard(quota.toHard()).endSpec()
                .build();
    }

    private void apply(HasMetadata resource) {
        applier.apply(resource);
    }
}
