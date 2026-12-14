package fr.polystack.k8s;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.RequestConfig;
import io.fabric8.kubernetes.client.RequestConfigBuilder;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Two ways to talk to Kubernetes:
 * <ul>
 *   <li>{@link #admin()}: the PolyStack ServiceAccount, for installation and administration;</li>
 *   <li>{@link #asUser(String)}: on behalf of the user (Impersonate-* headers). The apiserver
 *       then enforces RBAC: a request to another user's namespace is denied
 *       by Kubernetes, not by Java code.</li>
 * </ul>
 */
@ApplicationScoped
public class Clients {

    @Inject
    KubernetesClient client;

    public KubernetesClient admin() {
        return client;
    }

    /** Derived client: it shares the main client's HTTP connection and must not be closed. */
    public KubernetesClient asUser(String username) {
        RequestConfig config = new RequestConfigBuilder().build();
        config.setImpersonateUsername(Identity.kubernetesUser(username));
        config.setImpersonateGroups(Identity.GROUP);
        return client.newClient(config).adapt(KubernetesClient.class);
    }
}
