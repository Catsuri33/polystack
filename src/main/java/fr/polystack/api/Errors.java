package fr.polystack.api;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** Erreurs de l'API au format { "message": "..." }, affiché tel quel par la console. */
public final class Errors {

    private Errors() {
    }

    public static WebApplicationException of(Response.Status status, String message) {
        return new WebApplicationException(Response.status(status)
                .entity(Map.of("message", message)).type(MediaType.APPLICATION_JSON).build());
    }

    public static WebApplicationException badRequest(String message) {
        return of(Response.Status.BAD_REQUEST, message);
    }

    public static WebApplicationException notFound(String message) {
        return of(Response.Status.NOT_FOUND, message);
    }

    public static WebApplicationException conflict(String message) {
        return of(Response.Status.CONFLICT, message);
    }
}
