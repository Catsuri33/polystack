package fr.polycloud.catalog;

import io.fabric8.kubernetes.api.model.GenericKubernetesResource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lecture des status.conditions d'une ressource générique. */
public final class Conditions {

    private Conditions() {
    }

    public static boolean isTrue(GenericKubernetesResource r, String type) {
        return find(r, type).map(c -> "True".equals(c.get("status"))).orElse(false);
    }

    public static Optional<Map<?, ?>> find(GenericKubernetesResource r, String type) {
        if (!(r.get("status", "conditions") instanceof List<?> conditions)) {
            return Optional.empty();
        }
        return conditions.stream()
                .filter(Map.class::isInstance).<Map<?, ?>>map(Map.class::cast)
                .filter(c -> type.equals(c.get("type")))
                .findFirst();
    }
}
