package fr.polycloud.k8s;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.GenericKubernetesResourceList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import io.fabric8.kubernetes.client.dsl.base.ResourceDefinitionContext;

/**
 * Ressources KubeVirt et CDI, manipulées en objets génériques : KubeVirt n'a pas de client Java
 * officiel, et PolyCloud n'en lit que quelques champs. Les définitions sont explicites
 * (pas de découverte d'API à chaque appel).
 */
public final class KubeVirt {

    public static final String IMAGES_NAMESPACE = "polycloud-images";

    public static final ResourceDefinitionContext VM = context("kubevirt.io", "v1", "VirtualMachine", "virtualmachines", true);
    public static final ResourceDefinitionContext VMI = context("kubevirt.io", "v1", "VirtualMachineInstance", "virtualmachineinstances", true);
    public static final ResourceDefinitionContext DATA_SOURCE = context("cdi.kubevirt.io", "v1beta1", "DataSource", "datasources", true);
    public static final ResourceDefinitionContext CLUSTER_INSTANCETYPE = context("instancetype.kubevirt.io", "v1beta1",
            "VirtualMachineClusterInstancetype", "virtualmachineclusterinstancetypes", false);

    private KubeVirt() {
    }

    public static MixedOperation<GenericKubernetesResource, GenericKubernetesResourceList, Resource<GenericKubernetesResource>> of(
            KubernetesClient client, ResourceDefinitionContext context) {
        return client.genericKubernetesResources(context);
    }

    private static ResourceDefinitionContext context(String group, String version, String kind, String plural, boolean namespaced) {
        return new ResourceDefinitionContext.Builder()
                .withGroup(group).withVersion(version).withKind(kind).withPlural(plural).withNamespaced(namespaced)
                .build();
    }
}
