package fr.polycloud.users;

import fr.polycloud.api.Errors;
import fr.polycloud.auth.Account;
import fr.polycloud.k8s.Clients;
import fr.polycloud.k8s.Identity;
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

/** L'espace de l'utilisateur connecté. Tout est lu en son nom (impersonation). */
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
                .orElseThrow(() -> Errors.notFound("Aucun quota pour ce compte."));
        return new QuotaView(Identity.namespace(username), Quota.fromHard(rq.getSpec().getHard()), UserResource.used(rq));
    }

    /** Fichier de connexion à son nom, pour utiliser kubectl avec les mêmes droits que la console. */
    @GET
    @Path("/kubeconfig")
    @Produces("application/yaml")
    public Response kubeconfig() {
        String username = identity.getPrincipal().getName();
        return Response.ok(kubeconfigs.kubeconfig(username))
                .header("Content-Disposition", "attachment; filename=\"polycloud-" + username + ".kubeconfig\"")
                .build();
    }
}
