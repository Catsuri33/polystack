package fr.polystack.api;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** API errors as { "message": "..." }, shown as is by the console. */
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
