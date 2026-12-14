package fr.polycloud.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * État de PolyCloud, lu par la console au chargement.
 * Le Bootstrap (étape 2) y ajoutera l'avancement de l'installation.
 */
@Path("/api/status")
@Produces(MediaType.APPLICATION_JSON)
public class StatusResource {

    @ConfigProperty(name = "quarkus.application.version")
    String version;

    public record Status(String name, String version) {}

    @GET
    public Status status() {
        return new Status("PolyCloud", version);
    }
}
