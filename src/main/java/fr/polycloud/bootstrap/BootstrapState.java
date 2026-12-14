package fr.polycloud.bootstrap;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Avancement de l'installation, exposé par /api/status.
 * Ce n'est pas une donnée métier : chaque réplica le recalcule à son démarrage.
 */
@ApplicationScoped
public class BootstrapState {

    public enum Phase { PENDING, RUNNING, DONE, FAILED }

    public record Step(String id, String label, Phase phase, String message) {}

    private final List<Step> steps = new CopyOnWriteArrayList<>();
    private volatile boolean ready;
    private volatile boolean enabled = true;

    void declare(List<Step> all) {
        steps.clear();
        steps.addAll(all);
    }

    void update(String id, Phase phase, String message) {
        steps.replaceAll(s -> s.id().equals(id) ? new Step(s.id(), s.label(), phase, message) : s);
    }

    void markReady() {
        ready = true;
    }

    void disable() {
        enabled = false;
        ready = true;
    }

    public boolean isReady() {
        return ready;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public List<Step> steps() {
        return List.copyOf(steps);
    }
}
