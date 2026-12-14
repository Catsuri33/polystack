package fr.polycloud.catalog;

import fr.polycloud.auth.Account;
import fr.polycloud.k8s.Clients;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

/** Catalogue lu au nom de l'utilisateur : il n'en voit que ce que RBAC lui permet de lire. */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
@Blocking
public class CatalogResource {

    @Inject
    Catalog catalog;

    @Inject
    Clients clients;

    @Inject
    SecurityIdentity identity;

    @GET
    @Path("/images")
    public List<Catalog.Image> images() {
        return catalog.images(client());
    }

    @GET
    @Path("/flavors")
    public List<Catalog.Flavor> flavors() {
        return catalog.flavors(client());
    }

    private KubernetesClient client() {
        return identity.hasRole(Account.ROLE_ADMIN) ? clients.admin() : clients.asUser(identity.getPrincipal().getName());
    }
}
