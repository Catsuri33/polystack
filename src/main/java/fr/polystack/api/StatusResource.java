package fr.polystack.api;

import fr.polystack.bootstrap.BootstrapState;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;

/** État de PolyStack, lu par la console : version et avancement de l'installation. */
@Path("/api/status")
@Produces(MediaType.APPLICATION_JSON)
public class StatusResource {

    @ConfigProperty(name = "quarkus.application.version")
    String version;

    @Inject
    BootstrapState bootstrap;

    public record Status(String name, String version, boolean ready, List<BootstrapState.Step> steps) {}

    @GET
    public Status status() {
        return new Status("PolyStack", version, bootstrap.isReady(), bootstrap.steps());
    }
}
