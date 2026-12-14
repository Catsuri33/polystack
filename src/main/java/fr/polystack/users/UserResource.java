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

/** User account management by the administrator. */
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

    /** A user, their quota and usage, read from Kubernetes. */
    public record UserView(String username, String namespace, Quota quota, Map<String, String> used) {}

    @GET
    public List<UserView> list() {
        return accounts.users().stream().map(a -> view(a.username())).toList();
    }

    @POST
    public Response create(NewUser body) {
        if (body == null || body.username() == null || !AccountStore.USERNAME.matcher(body.username()).matches()) {
            throw Errors.badRequest("Invalid username: lowercase letters, digits and hyphens, 30 characters at most.");
        }
        if (body.password() == null || body.password().length() < 8) {
            throw Errors.badRequest("The password must be at least 8 characters long.");
        }
        Quota quota = body.quota() != null ? body.quota() : Quota.defaults();
        String invalid = quota.validate();
        if (invalid != null) {
            throw Errors.badRequest(invalid);
        }
        if (accounts.find(body.username()).isPresent()) {
            throw Errors.conflict("Account \"" + body.username() + "\" already exists.");
        }
        // Space first (idempotent), account next: a failure in between can be replayed without conflict.
        provisioner.provision(body.username(), quota);
        if (!accounts.create(body.username(), body.password())) {
            throw Errors.conflict("Account \"" + body.username() + "\" already exists.");
        }
        return Response.status(Response.Status.CREATED).entity(view(body.username())).build();
    }

    @PUT
    @Path("/{username}/quota")
    public UserView updateQuota(@PathParam("username") String username, Quota quota) {
        requireUser(username);
        String invalid = quota == null ? "Missing quota." : quota.validate();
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
                .orElseThrow(() -> Errors.notFound("User \"" + username + "\" not found."));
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
