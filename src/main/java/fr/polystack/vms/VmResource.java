package fr.polystack.vms;

import fr.polystack.auth.Account;
import fr.polystack.k8s.Clients;
import fr.polystack.k8s.Identity;
import fr.polystack.k8s.KubeVirt;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.Watch;
import io.fabric8.kubernetes.client.Watcher;
import io.fabric8.kubernetes.client.WatcherException;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.RestStreamElementType;

import java.time.Duration;
import java.util.List;

/** Virtual machines of the signed-in user, managed on their behalf (impersonation). */
@Path("/api/vms")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Account.ROLE_USER)
@Blocking
public class VmResource {

    /** Sends the full state now and then, even without changes: resynchronises the console. */
    static final Duration HEARTBEAT = Duration.ofSeconds(30);
    /** Changes arriving within this window trigger a single refresh. */
    static final Duration COALESCE = Duration.ofMillis(300);
    private static final Object REFRESH = new Object();

    @Inject
    VmService vms;

    @Inject
    Clients clients;

    @Inject
    SecurityIdentity identity;

    @GET
    public List<VmService.VmView> list() {
        return vms.list(as(), username());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response create(VmService.NewVm body) {
        return Response.status(Response.Status.CREATED).entity(vms.create(as(), username(), body)).build();
    }

    @POST
    @Path("/{name}/start")
    public Response start(@PathParam("name") String name) {
        vms.start(as(), username(), name);
        return Response.noContent().build();
    }

    @POST
    @Path("/{name}/stop")
    public Response stop(@PathParam("name") String name) {
        vms.stop(as(), username(), name);
        return Response.noContent().build();
    }

    @POST
    @Path("/{name}/restart")
    public Response restart(@PathParam("name") String name) {
        vms.restart(as(), username(), name);
        return Response.noContent().build();
    }

    @DELETE
    @Path("/{name}")
    public Response delete(@PathParam("name") String name) {
        vms.delete(as(), username(), name);
        return Response.noContent().build();
    }

    /**
     * Real time: the full list of VMs, sent again on every change to a VM or an
     * instance (Kubernetes watch on behalf of the user). The browser reconnects by itself.
     *
     * <p>Watch events and heartbeat ticks arrive on Vert.x I/O threads, which the Kubernetes
     * client itself needs to receive responses: they only emit a refresh signal. The blocking
     * list call runs on a worker thread, once per burst of changes.
     */
    @GET
    @Path("/events")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<List<VmService.VmView>> events() {
        String username = username();
        KubernetesClient as = as();
        String ns = Identity.namespace(username);

        Multi<Object> changes = Multi.createFrom().emitter(emitter -> {
            Watcher<GenericKubernetesResource> watcher = new Watcher<>() {
                @Override
                public void eventReceived(Action action, GenericKubernetesResource resource) {
                    emitter.emit(REFRESH);
                }

                @Override
                public void onClose(WatcherException cause) {
                    emitter.fail(cause);
                }
            };
            Watch vmWatch = KubeVirt.of(as, KubeVirt.VM).inNamespace(ns).watch(watcher);
            Watch vmiWatch = KubeVirt.of(as, KubeVirt.VMI).inNamespace(ns).watch(watcher);
            emitter.onTermination(() -> {
                vmWatch.close();
                vmiWatch.close();
            });
            emitter.emit(REFRESH);
        });
        Multi<Object> heartbeat = Multi.createFrom().ticks().every(HEARTBEAT).map(tick -> REFRESH);

        return Multi.createBy().merging().streams(
                        // Opening the watches blocks too: subscribe on a worker thread.
                        changes.runSubscriptionOn(Infrastructure.getDefaultWorkerPool()),
                        heartbeat)
                .group().intoLists().every(COALESCE)
                .select().where(signals -> !signals.isEmpty())
                .emitOn(Infrastructure.getDefaultWorkerPool())
                .map(signals -> vms.list(as, username));
    }

    private String username() {
        return identity.getPrincipal().getName();
    }

    private KubernetesClient as() {
        return clients.asUser(username());
    }
}
