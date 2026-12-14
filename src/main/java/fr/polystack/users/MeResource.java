package fr.polystack.users;

import fr.polystack.api.Errors;
import fr.polystack.auth.Account;
import fr.polystack.k8s.Clients;
import fr.polystack.k8s.Identity;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.common.annotation.Blocking;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** The signed-in user's space. Everything is read on their behalf (impersonation). */
@Path("/api/me")
@RolesAllowed(Account.ROLE_USER)
@Blocking
public class MeResource {

    @Inject
    SecurityIdentity identity;

    @Inject
    Clients clients;

    @Inject
    UserProvisioner provisioner;

    @Inject
    KubeconfigService kubeconfigs;

    public record QuotaView(String namespace, Quota quota, Map<String, String> used) {}

    @GET
    @Path("/quota")
    @Produces(MediaType.APPLICATION_JSON)
    public QuotaView quota() {
        String username = identity.getPrincipal().getName();
        ResourceQuota rq = provisioner.quota(clients.asUser(username), username)
                .orElseThrow(() -> Errors.notFound("No quota for this account."));
        return new QuotaView(Identity.namespace(username), Quota.fromHard(rq.getSpec().getHard()), UserResource.used(rq));
    }

    /** Connection file in the user's name, to use kubectl with the same permissions as the console. */
    @GET
    @Path("/kubeconfig")
    @Produces("application/yaml")
    public Response kubeconfig() {
        String username = identity.getPrincipal().getName();
        return Response.ok(kubeconfigs.kubeconfig(username))
                .header("Content-Disposition", "attachment; filename=\"polystack-" + username + ".kubeconfig\"")
                .build();
    }
}
