package fr.polystack.auth;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** Connexion, déconnexion et compte courant. */
@Path("/api/auth")
@Produces(MediaType.APPLICATION_JSON)
@Blocking
public class AuthResource {

    @Inject
    AccountStore accounts;

    @Inject
    SessionTokens tokens;

    @Inject
    SecurityIdentity identity;

    public record Credentials(String username, String password) {}

    @POST
    @Path("/login")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response login(Credentials credentials) {
        if (credentials == null) {
            return error(Response.Status.BAD_REQUEST, "Identifiant et mot de passe requis.");
        }
        return accounts.authenticate(credentials.username(), credentials.password())
                .map(account -> Response.ok(account).cookie(cookie(tokens.issue(account), (int) SessionTokens.LIFETIME.toSeconds())).build())
                .orElseGet(() -> error(Response.Status.UNAUTHORIZED, "Identifiant ou mot de passe incorrect."));
    }

    @POST
    @Path("/logout")
    public Response logout() {
        return Response.noContent().cookie(cookie("", 0)).build();
    }

    /** Le compte doit toujours exister : un compte supprimé perd sa session. */
    @GET
    @Path("/me")
    @Authenticated
    public Response me() {
        return accounts.find(identity.getPrincipal().getName())
                .map(account -> Response.ok(account).build())
                .orElseGet(() -> error(Response.Status.UNAUTHORIZED, "Ce compte n'existe plus."));
    }

    /**
     * HttpOnly : illisible par JavaScript. SameSite=Strict : pas envoyé par un autre site (CSRF).
     * Pas de Secure : la console est servie en HTTP sur le NodePort.
     */
    private static NewCookie cookie(String value, int maxAge) {
        return new NewCookie.Builder(SessionTokens.COOKIE)
                .value(value)
                .path("/")
                .httpOnly(true)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAge)
                .build();
    }

    static Response error(Response.Status status, String message) {
        return Response.status(status).entity(Map.of("message", message)).type(MediaType.APPLICATION_JSON).build();
    }
}
