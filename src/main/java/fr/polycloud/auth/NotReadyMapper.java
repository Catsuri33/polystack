package fr.polycloud.auth;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/** Tant que l'installation n'est pas finie, l'API répond 503 avec un message clair. */
@Provider
public class NotReadyMapper implements ExceptionMapper<SessionTokens.NotReadyException> {

    @Override
    public Response toResponse(SessionTokens.NotReadyException e) {
        return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                .entity(Map.of("message", e.getMessage()))
                .type(MediaType.APPLICATION_JSON)
                .build();
    }
}
