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

/** Login, logout and current account. */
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
            return error(Response.Status.BAD_REQUEST, "Username and password are required.");
        }
        return accounts.authenticate(credentials.username(), credentials.password())
                .map(account -> Response.ok(account).cookie(cookie(tokens.issue(account), (int) SessionTokens.LIFETIME.toSeconds())).build())
                .orElseGet(() -> error(Response.Status.UNAUTHORIZED, "Wrong username or password."));
    }

    @POST
    @Path("/logout")
    public Response logout() {
        return Response.noContent().cookie(cookie("", 0)).build();
    }

    /** The account must still exist: a deleted account loses its session. */
    @GET
    @Path("/me")
    @Authenticated
    public Response me() {
        return accounts.find(identity.getPrincipal().getName())
                .map(account -> Response.ok(account).build())
                .orElseGet(() -> error(Response.Status.UNAUTHORIZED, "This account no longer exists."));
    }

    /**
     * HttpOnly: unreadable from JavaScript. SameSite=Strict: not sent by another site (CSRF).
     * No Secure flag: the console is served over HTTP on the NodePort.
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
