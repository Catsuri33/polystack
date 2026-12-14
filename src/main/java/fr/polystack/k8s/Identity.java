package fr.polystack.k8s;

/**
 * Correspondance entre un compte PolyStack et son identité Kubernetes.
 * C'est la même pour la console (impersonation) et pour le kubeconfig (certificat client) :
 * les droits sont donc exactement les mêmes des deux côtés.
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
