package fr.polystack.k8s;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.RequestConfig;
import io.fabric8.kubernetes.client.RequestConfigBuilder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Deux façons de parler à Kubernetes :
 * <ul>
 *   <li>{@link #admin()} : le ServiceAccount de PolyStack, pour l'installation et l'administration ;</li>
 *   <li>{@link #asUser(String)} : au nom de l'utilisateur (en-têtes Impersonate-*). C'est alors
 *       l'apiserver qui applique les droits RBAC : une requête vers le namespace d'un autre
 *       est refusée par Kubernetes, pas par du code Java.</li>
 * </ul>
 */
@ApplicationScoped
public class Clients {

    @Inject
    KubernetesClient client;

    public KubernetesClient admin() {
        return client;
    }

    /** Client dérivé : il partage la connexion HTTP du client principal, il ne faut pas le fermer. */
    public KubernetesClient asUser(String username) {
        RequestConfig config = new RequestConfigBuilder().build();
        config.setImpersonateUsername(Identity.kubernetesUser(username));
        config.setImpersonateGroups(Identity.GROUP);
        return client.newClient(config).adapt(KubernetesClient.class);
    }
}
