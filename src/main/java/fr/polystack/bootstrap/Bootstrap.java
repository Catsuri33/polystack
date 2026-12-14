package fr.polystack.bootstrap;

import fr.polystack.bootstrap.BootstrapState.Phase;
import fr.polystack.bootstrap.BootstrapState.Step;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.apiextensions.v1.CustomResourceDefinition;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.quarkus.logging.Log;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Installe au démarrage tout ce dont PolyStack a besoin, sur un cluster nu.
 *
 * <p>Chaque étape est idempotente (server-side apply, ou création seulement si absent) :
 * relancer l'installation, redémarrer le pod ou lancer plusieurs réplicas ne casse ni ne duplique rien.
 * En cas d'erreur, tout est rejoué après une pause, jusqu'à réussir.
 */
@ApplicationScoped
public class Bootstrap {

    static final String FIELD_MANAGER = "polystack";
    private static final Duration RETRY_DELAY = Duration.ofSeconds(15);

    @Inject
    KubernetesClient client;

    @Inject
    BootstrapState state;

    @Inject
    Accounts accounts;

    @ConfigProperty(name = "polystack.bootstrap.enabled", defaultValue = "true")
    boolean enabled;

    private volatile boolean stopping;
    private Thread worker;

    private interface Action {
        void run() throws Exception;
    }

    private record Task(String id, String label, Action action) {}

    private List<Task> tasks() {
        return List.of(
                new Task("storage", "Stockage (local-path)",
                        () -> apply("01-local-path-storage.yaml")),
                new Task("kubevirt-operator", "Opérateur KubeVirt", () -> {
                    apply("02-kubevirt-operator.yaml");
                    waitCrd("kubevirts.kubevirt.io");
                }),
                new Task("kubevirt", "KubeVirt", () -> apply("03-kubevirt-cr.yaml")),
                new Task("cdi-operator", "Opérateur CDI (import d'images)", () -> {
                    apply("04-cdi-operator.yaml");
                    waitCrd("cdis.cdi.kubevirt.io");
                }),
                new Task("cdi", "CDI", () -> apply("05-cdi-cr.yaml")),
                new Task("kubevirt-ready", "Attente de KubeVirt",
                        () -> waitDeployed("kubevirt.io/v1", "KubeVirt", "kubevirt", "kubevirt")),
                new Task("cdi-ready", "Attente de CDI",
                        () -> waitDeployed("cdi.kubevirt.io/v1beta1", "CDI", null, "cdi")),
                new Task("catalogue", "Images, gabarits et rôles", () -> apply("10-catalogue.yaml")),
                new Task("session-key", "Clé de signature des sessions", accounts::ensureSessionKey),
                new Task("admin", "Compte administrateur", accounts::ensureAdmin));
    }

    void onStart(@Observes StartupEvent ev) {
        List<Task> tasks = tasks();
        state.declare(tasks.stream().map(t -> new Step(t.id(), t.label(), Phase.PENDING, null)).toList());
        if (!enabled) {
            Log.info("Bootstrap désactivé (polystack.bootstrap.enabled=false)");
            state.disable();
            return;
        }
        worker = Thread.ofVirtual().name("polystack-bootstrap").start(() -> runUntilDone(tasks));
    }

    void onStop(@Observes ShutdownEvent ev) {
        stopping = true;
        if (worker != null) {
            worker.interrupt();
        }
    }

    private void runUntilDone(List<Task> tasks) {
        while (!stopping) {
            if (runOnce(tasks)) {
                state.markReady();
                Log.info("PolyStack est installé et prêt.");
                return;
            }
            try {
                Thread.sleep(RETRY_DELAY);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private boolean runOnce(List<Task> tasks) {
        for (Task task : tasks) {
            if (stopping) {
                return false;
            }
            state.update(task.id(), Phase.RUNNING, null);
            Log.infof("Bootstrap : %s…", task.label());
            try {
                task.action().run();
                state.update(task.id(), Phase.DONE, null);
            } catch (Exception e) {
                String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                Log.warnf(e, "Bootstrap : échec de « %s », nouvel essai dans %ds", task.label(), RETRY_DELAY.toSeconds());
                state.update(task.id(), Phase.FAILED, message);
                return false;
            }
        }
        return true;
    }

    /** Applique un fichier de bootstrap/ ressource par ressource, en server-side apply. */
    private void apply(String file) {
        for (HasMetadata item : load(client, file)) {
            if (item instanceof GenericKubernetesResource r && "DataVolume".equals(r.getKind())) {
                createDataVolumeIfAbsent(r);
            } else {
                client.resource(item).fieldManager(FIELD_MANAGER).forceConflicts().serverSideApply();
            }
        }
    }

    /**
     * Un DataVolume d'image n'est créé que si ni lui ni son PVC n'existent :
     * le spec d'un DataVolume est immuable, et CDI peut le supprimer une fois l'import fini.
     * Le réappliquer relancerait un import.
     */
    private void createDataVolumeIfAbsent(GenericKubernetesResource dv) {
        String ns = dv.getMetadata().getNamespace();
        String name = dv.getMetadata().getName();
        boolean dvExists = client.genericKubernetesResources(dv.getApiVersion(), dv.getKind())
                .inNamespace(ns).withName(name).get() != null;
        boolean pvcExists = client.persistentVolumeClaims().inNamespace(ns).withName(name).get() != null;
        if (!dvExists && !pvcExists) {
            client.resource(dv).fieldManager(FIELD_MANAGER).serverSideApply();
        }
    }

    static List<HasMetadata> load(KubernetesClient client, String file) {
        try (InputStream in = Bootstrap.class.getResourceAsStream("/bootstrap/" + file)) {
            if (in == null) {
                throw new IllegalStateException("Manifeste introuvable : bootstrap/" + file);
            }
            return client.load(in).items();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void waitCrd(String name) {
        client.apiextensions().v1().customResourceDefinitions().withName(name)
                .waitUntilCondition(Bootstrap::established, 5, TimeUnit.MINUTES);
    }

    private static boolean established(CustomResourceDefinition crd) {
        return crd != null && crd.getStatus() != null && crd.getStatus().getConditions() != null
                && crd.getStatus().getConditions().stream()
                .anyMatch(c -> "Established".equals(c.getType()) && "True".equals(c.getStatus()));
    }

    /** Attend que l'opérateur ait fini de déployer son composant (status.phase = Deployed). */
    private void waitDeployed(String apiVersion, String kind, String namespace, String name) {
        var resources = client.genericKubernetesResources(apiVersion, kind);
        var resource = namespace == null ? resources.withName(name) : resources.inNamespace(namespace).withName(name);
        resource.waitUntilCondition(r -> r != null && "Deployed".equals(r.get("status", "phase")), 20, TimeUnit.MINUTES);
    }
}
