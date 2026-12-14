package fr.polystack.auth;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/** Until the installation is finished, the API answers 503 with a clear message. */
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
