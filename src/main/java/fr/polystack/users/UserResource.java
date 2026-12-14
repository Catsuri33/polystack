package fr.polystack.users;

import fr.polystack.api.Errors;
import fr.polystack.auth.Account;
import fr.polystack.auth.AccountStore;
import fr.polystack.k8s.Clients;
import fr.polystack.k8s.Identity;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;
import io.smallrye.common.annotation.Blocking;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Gestion des comptes utilisateurs par l'administrateur. */
@Path("/api/admin/users")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed(Account.ROLE_ADMIN)
@Blocking
public class UserResource {

    @Inject
    AccountStore accounts;

    @Inject
    UserProvisioner provisioner;

    @Inject
    Clients clients;

    public record NewUser(String username, String password, Quota quota) {}

    /** Un utilisateur, son quota et sa consommation, relus dans Kubernetes. */
    public record UserView(String username, String namespace, Quota quota, Map<String, String> used) {}

    @GET
    public List<UserView> list() {
        return accounts.users().stream().map(a -> view(a.username())).toList();
    }

    @POST
    public Response create(NewUser body) {
        if (body == null || body.username() == null || !AccountStore.USERNAME.matcher(body.username()).matches()) {
            throw Errors.badRequest("Identifiant invalide : lettres minuscules, chiffres et tirets, 30 caractères au plus.");
        }
        if (body.password() == null || body.password().length() < 8) {
            throw Errors.badRequest("Le mot de passe doit faire au moins 8 caractères.");
        }
        Quota quota = body.quota() != null ? body.quota() : Quota.defaults();
        String invalid = quota.validate();
        if (invalid != null) {
            throw Errors.badRequest(invalid);
        }
        if (accounts.find(body.username()).isPresent()) {
            throw Errors.conflict("Le compte « " + body.username() + " » existe déjà.");
        }
        // L'espace d'abord (idempotent), le compte ensuite : un échec au milieu se rejoue sans conflit.
        provisioner.provision(body.username(), quota);
        if (!accounts.create(body.username(), body.password())) {
            throw Errors.conflict("Le compte « " + body.username() + " » existe déjà.");
        }
        return Response.status(Response.Status.CREATED).entity(view(body.username())).build();
    }

    @PUT
    @Path("/{username}/quota")
    public UserView updateQuota(@PathParam("username") String username, Quota quota) {
        requireUser(username);
        String invalid = quota == null ? "Quota manquant." : quota.validate();
        if (invalid != null) {
            throw Errors.badRequest(invalid);
        }
        provisioner.updateQuota(username, quota);
        return view(username);
    }

    @DELETE
    @Path("/{username}")
    public Response delete(@PathParam("username") String username) {
        requireUser(username);
        accounts.delete(username);
        provisioner.deprovision(username);
        return Response.noContent().build();
    }

    private void requireUser(String username) {
        accounts.find(username)
                .filter(a -> !a.isAdmin())
                .orElseThrow(() -> Errors.notFound("Utilisateur « " + username + " » introuvable."));
    }

    private UserView view(String username) {
        ResourceQuota rq = provisioner.quota(clients.admin(), username).orElse(null);
        Quota quota = rq == null ? null : Quota.fromHard(rq.getSpec().getHard());
        return new UserView(username, Identity.namespace(username), quota, used(rq));
    }

    static Map<String, String> used(ResourceQuota rq) {
        Map<String, String> used = new TreeMap<>();
        if (rq != null && rq.getStatus() != null && rq.getStatus().getUsed() != null) {
            rq.getStatus().getUsed().forEach((k, v) -> used.put(k, v.toString()));
        }
        return used;
    }

    static Map<String, String> hard(Map<String, Quantity> hard) {
        Map<String, String> out = new TreeMap<>();
        hard.forEach((k, v) -> out.put(k, v.toString()));
        return out;
    }
}
