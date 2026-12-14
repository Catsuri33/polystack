package fr.polystack.k8s;

/**
 * Mapping between a PolyStack account and its Kubernetes identity.
 * It is the same for the console (impersonation) and for the kubeconfig (client certificate),
 * so the permissions are exactly the same on both sides.
 */
public final class Identity {

    public static final String GROUP = "polystack:users";
    public static final String NAMESPACE_PREFIX = "pc-";
    public static final String LABEL_USER = "polystack.io/user";
    public static final String LABEL_PART_OF = "app.kubernetes.io/part-of";

    private Identity() {
    }

    public static String kubernetesUser(String username) {
        return "polystack:" + username;
    }

    public static String namespace(String username) {
        return NAMESPACE_PREFIX + username;
    }
}
