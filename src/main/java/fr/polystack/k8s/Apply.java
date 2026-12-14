package fr.polystack.k8s;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonDeletingOperation;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Applique une ressource de façon idempotente : server-side apply (field manager « polystack »).
 * Seuls les champs écrits par PolyStack lui appartiennent ; ceux ajoutés par Kubernetes
 * ou par d'autres contrôleurs sont conservés.
 *
 * <p>Le faux apiserver des tests ne gère pas le server-side apply : ils utilisent
 * polystack.apply.server-side=false (création, ou mise à jour si la ressource existe).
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
