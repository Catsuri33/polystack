package fr.polycloud.api;

import io.fabric8.kubernetes.client.KubernetesClientException;
import io.quarkus.logging.Log;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/**
 * Traduit les refus de Kubernetes en réponses HTTP claires.
 * Un 403 vient de l'apiserver lui-même (RBAC de l'utilisateur impersoné),
 * un dépassement de quota aussi : on relaie son message.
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
            message = "Quota dépassé : " + reason;
        } else if (code == 403) {
            status = 403;
            message = "Refusé par Kubernetes : " + reason;
        } else if (code == 404) {
            status = 404;
            message = "Ressource introuvable.";
        } else if (code == 409) {
            status = 409;
            message = "Conflit : " + reason;
        } else if (code == 422 || code == 400) {
            status = 400;
            message = "Demande invalide : " + reason;
        } else {
            Log.error("Erreur Kubernetes", e);
            status = 502;
            message = "Erreur de Kubernetes : " + reason;
        }
        return Response.status(status).entity(Map.of("message", message)).type(MediaType.APPLICATION_JSON).build();
    }
}
