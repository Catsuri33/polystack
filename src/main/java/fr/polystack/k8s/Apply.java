package fr.polystack.k8s;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Applies a resource idempotently: server-side apply (field manager "polystack").
 * Only the fields written by PolyStack belong to it; those added by Kubernetes
 * or by other controllers are kept.
 *
 * <p>The fake apiserver used in tests does not support server-side apply: tests use
 * polystack.apply.server-side=false (create, or update if the resource exists).
 */
@ApplicationScoped
public class Apply {

    public static final String FIELD_MANAGER = "polystack";

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polystack.apply.server-side", defaultValue = "true")
    boolean serverSide;

    public <T extends HasMetadata> T apply(T resource) {
        if (serverSide) {
            return client.resource(resource).fieldManager(FIELD_MANAGER).forceConflicts().serverSideApply();
        }
        return client.resource(resource).createOr(NonDeletingOperation::update);
    }
}
