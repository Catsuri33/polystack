package fr.polystack.api;

import io.fabric8.kubernetes.client.KubernetesClientException;
import io.quarkus.logging.Log;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/**
 * Turns Kubernetes refusals into clear HTTP responses.
 * A 403 comes from the apiserver itself (RBAC of the impersonated user),
 * and so does a quota overrun: its message is passed on.
 */
@Provider
public class KubernetesErrorMapper implements ExceptionMapper<KubernetesClientException> {

    @Override
    public Response toResponse(KubernetesClientException e) {
        int code = e.getCode();
        String reason = e.getStatus() != null && e.getStatus().getMessage() != null ? e.getStatus().getMessage() : e.getMessage();
        String message;
        int status;
        if (reason != null && reason.contains("exceeded quota")) {
            status = 403;
            message = "Quota exceeded: " + reason;
        } else if (code == 403) {
            status = 403;
            message = "Denied by Kubernetes: " + reason;
        } else if (code == 404) {
            status = 404;
            message = "Resource not found.";
        } else if (code == 409) {
            status = 409;
            message = "Conflict: " + reason;
        } else if (code == 422 || code == 400) {
            status = 400;
            message = "Invalid request: " + reason;
        } else {
            Log.error("Kubernetes error", e);
            status = 502;
            message = "Kubernetes error: " + reason;
        }
        return Response.status(status).entity(Map.of("message", message)).type(MediaType.APPLICATION_JSON).build();
    }
}
