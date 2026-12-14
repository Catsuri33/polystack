package fr.polystack.users;

import fr.polystack.k8s.Apply;
import fr.polystack.k8s.Identity;
import fr.polystack.k8s.KubeVirt;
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
 * Creates a user's space: namespace, quota, permissions, network isolation.
 * Everything goes through server-side apply: re-running duplicates nothing.
 */
@ApplicationScoped
public class UserProvisioner {

    public static final String QUOTA_NAME = "polystack-quota";

    @Inject
    KubernetesClient client;

    @Inject
    Apply applier;

    /** Creates the user's space with the given quota. */
    public void provision(String username, Quota quota) {
        reconcile(username);
        apply(resourceQuota(username, quota));
    }

    /**
     * Applies everything in the user's space except the quota: namespace, defaults, permissions,
     * network isolation. Run again at startup for existing users, so upgrades reach them too.
     */
    public void reconcile(String username) {
        String ns = Identity.namespace(username);
        Map<String, String> labels = Map.of(Identity.LABEL_PART_OF, "polystack", Identity.LABEL_USER, username);

        apply(new NamespaceBuilder()
                .withNewMetadata().withName(ns).withLabels(labels)
                // KubeVirt virt-launcher pods comply with the baseline level.
                .addToLabels("pod-security.kubernetes.io/enforce", "baseline")
                .endMetadata().build());

        // Default requests: without them, a pod with no requests would be rejected by the quota.
        // No default limit: it would also apply to VMs and kill them.
        apply(new LimitRangeBuilder()
                .withNewMetadata().withName("polystack-defaults").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec().addNewLimit().withType("Container")
                .withDefaultRequest(Map.of("cpu", new Quantity("100m"), "memory", new Quantity("128Mi")))
                .endLimit().endSpec().build());

        // Permissions: the polystack-user ClusterRole, but only in this namespace.
        apply(new RoleBindingBuilder()
                .withNewMetadata().withName("polystack-user").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewRoleRef().withApiGroup("rbac.authorization.k8s.io").withKind("ClusterRole").withName("polystack-user").endRoleRef()
                .addNewSubject().withApiGroup("rbac.authorization.k8s.io").withKind("User")
                .withName(Identity.kubernetesUser(username)).endSubject()
                .build());

        // Network closed by default: only traffic from inside the namespace gets in.
        apply(new NetworkPolicyBuilder()
                .withNewMetadata().withName("polystack-default-deny").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec()
                .withNewPodSelector().endPodSelector()
                .withPolicyTypes("Ingress")
                .addNewIngress().addNewFrom().withNewPodSelector().endPodSelector().endFrom().endIngress()
                .endSpec().build());

        // Exception: CDI copies an image's disk into this namespace over the network
        // (source pod in polystack-images or cdi, receiving server here).
        apply(new NetworkPolicyBuilder()
                .withNewMetadata().withName("polystack-allow-cdi").withNamespace(ns).withLabels(labels).endMetadata()
                .withNewSpec()
                .withNewPodSelector().addToMatchLabels("app", "containerized-data-importer").endPodSelector()
                .withPolicyTypes("Ingress")
                .addNewIngress()
                .addNewFrom().withNewNamespaceSelector()
                .addNewMatchExpression().withKey("kubernetes.io/metadata.name").withOperator("In")
                .withValues(List.of("polystack-images", "cdi")).endMatchExpression()
                .endNamespaceSelector().endFrom()
                .endIngress()
                .endSpec().build());

        // Image cloning: when KubeVirt creates a VM disk, CDI checks the clone permission of the
        // VM's ServiceAccount, not of the user. Grant it to this namespace's ServiceAccounts only.
        apply(new RoleBindingBuilder()
                .withNewMetadata().withName(cloneBindingName(username)).withNamespace(KubeVirt.IMAGES_NAMESPACE)
                .withLabels(labels).endMetadata()
                .withNewRoleRef().withApiGroup("rbac.authorization.k8s.io").withKind("Role").withName("polystack-image-cloner").endRoleRef()
                .addNewSubject().withApiGroup("rbac.authorization.k8s.io").withKind("Group")
                .withName("system:serviceaccounts:" + ns).endSubject()
                .build());
    }

    public void updateQuota(String username, Quota quota) {
        apply(resourceQuota(username, quota));
    }

    public Optional<ResourceQuota> quota(KubernetesClient as, String username) {
        return Optional.ofNullable(as.resourceQuotas().inNamespace(Identity.namespace(username)).withName(QUOTA_NAME).get());
    }

    /**
     * Deletes the namespace (Kubernetes deletes its VMs, volumes and permissions with it)
     * and the clone permission granted in polystack-images.
     */
    public void deprovision(String username) {
        client.rbac().roleBindings().inNamespace(KubeVirt.IMAGES_NAMESPACE).withName(cloneBindingName(username)).delete();
        client.namespaces().withName(Identity.namespace(username)).delete();
    }

    static String cloneBindingName(String username) {
        return "polystack-image-cloner-" + username;
    }

    private ResourceQuota resourceQuota(String username, Quota quota) {
        return new ResourceQuotaBuilder()
                .withNewMetadata().withName(QUOTA_NAME).withNamespace(Identity.namespace(username))
                .addToLabels(Identity.LABEL_PART_OF, "polystack").addToLabels(Identity.LABEL_USER, username)
                .endMetadata()
                .withNewSpec().withHard(quota.toHard()).endSpec()
                .build();
    }

    private void apply(HasMetadata resource) {
        applier.apply(resource);
    }
}
