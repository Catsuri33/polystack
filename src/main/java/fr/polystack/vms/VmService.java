package fr.polystack.vms;

import fr.polystack.api.Errors;
import fr.polystack.catalog.Catalog;
import fr.polystack.catalog.Conditions;
import fr.polystack.k8s.Identity;
import fr.polystack.k8s.KubeVirt;
import fr.polystack.users.UserProvisioner;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.base.PatchContext;
import io.fabric8.kubernetes.client.dsl.base.PatchType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A user's virtual machines. Every operation goes through the impersonated client
 * given by the caller: Kubernetes enforces permissions and quota.
 */
@ApplicationScoped
public class VmService {

    /** The name is also used for the disk (&lt;name&gt;-root): short DNS label format. */
    static final Pattern NAME = Pattern.compile("[a-z]([a-z0-9-]{0,38}[a-z0-9])?");
    /** A single line: key type, base64 key, optional comment. */
    static final Pattern SSH_KEY = Pattern.compile(
            "(ssh-(rsa|ed25519)|ecdsa-sha2-nistp(256|384|521)|sk-(ssh-ed25519|ecdsa-sha2-nistp256)@openssh\\.com) [A-Za-z0-9+/]+={0,3}( [^\\r\\n]*)?");

    @Inject
    Catalog catalog;

    @Inject
    UserProvisioner provisioner;

    public record NewVm(String name, String image, String flavor, String sshKey) {}

    /**
     * A VM as the console shows it.
     *
     * @param status  KubeVirt status (Provisioning, Starting, Running, Stopped...)
     * @param message cause of a failure (quota, image...), otherwise null
     */
    public record VmView(String name, String image, String flavor, String status, boolean running,
                         String ip, String node, String message, String createdAt) {}

    public List<VmView> list(KubernetesClient as, String username) {
        String ns = Identity.namespace(username);
        Map<String, GenericKubernetesResource> instances = KubeVirt.of(as, KubeVirt.VMI).inNamespace(ns).list().getItems().stream()
                .collect(Collectors.toMap(r -> r.getMetadata().getName(), Function.identity()));
        return KubeVirt.of(as, KubeVirt.VM).inNamespace(ns).list().getItems().stream()
                .map(vm -> view(vm, instances.get(vm.getMetadata().getName())))
                .sorted(Comparator.comparing(VmView::name))
                .toList();
    }

    public VmView create(KubernetesClient as, String username, NewVm body) {
        if (body == null || body.name() == null || !NAME.matcher(body.name()).matches()) {
            throw Errors.badRequest("Invalid name: lowercase letters, digits and hyphens, 40 characters at most.");
        }
        if (body.sshKey() == null || !SSH_KEY.matcher(body.sshKey().strip()).matches()) {
            throw Errors.badRequest("Invalid SSH key: paste a public key on one line (e.g. \"ssh-ed25519 AAAA... you@machine\").");
        }
        Catalog.Image image = catalog.image(as, body.image() == null ? "" : body.image())
                .orElseThrow(() -> Errors.badRequest("Unknown image: " + body.image()));
        if (!image.ready()) {
            throw Errors.conflict("Image \"" + image.displayName() + "\" is still being imported. Try again in a few minutes.");
        }
        Catalog.Flavor flavor = catalog.flavor(as, body.flavor() == null ? "" : body.flavor())
                .orElseThrow(() -> Errors.badRequest("Unknown flavor: " + body.flavor()));

        String ns = Identity.namespace(username);
        var vms = KubeVirt.of(as, KubeVirt.VM).inNamespace(ns);
        if (vms.withName(body.name()).get() != null) {
            throw Errors.conflict("A VM named \"" + body.name() + "\" already exists.");
        }
        String overQuota = QuotaCheck.check(provisioner.quota(as, username).orElse(null), vms.list().getItems().size(), flavor);
        if (overQuota != null) {
            throw Errors.of(Response.Status.FORBIDDEN, overQuota);
        }
        GenericKubernetesResource created = vms.resource(
                VmSpecBuilder.build(username, body.name(), image.name(), flavor.name(), body.sshKey())).create();
        return view(created, null);
    }

    public void start(KubernetesClient as, String username, String name) {
        setRunStrategy(as, username, name, "Always");
    }

    public void stop(KubernetesClient as, String username, String name) {
        setRunStrategy(as, username, name, "Halted");
    }

    /** Restart: delete the instance; the VM (runStrategy Always) recreates one right away. */
    public void restart(KubernetesClient as, String username, String name) {
        require(as, username, name);
        var vmi = KubeVirt.of(as, KubeVirt.VMI).inNamespace(Identity.namespace(username)).withName(name);
        if (vmi.get() == null) {
            throw Errors.conflict("VM \"" + name + "\" is stopped: start it instead.");
        }
        vmi.delete();
    }

    /** The disk (the VM's DataVolume) is deleted with it. */
    public void delete(KubernetesClient as, String username, String name) {
        require(as, username, name);
        KubeVirt.of(as, KubeVirt.VM).inNamespace(Identity.namespace(username)).withName(name).delete();
    }

    private void setRunStrategy(KubernetesClient as, String username, String name, String strategy) {
        require(as, username, name);
        KubeVirt.of(as, KubeVirt.VM).inNamespace(Identity.namespace(username)).withName(name)
                .patch(PatchContext.of(PatchType.JSON_MERGE), "{\"spec\":{\"runStrategy\":\"" + strategy + "\"}}");
    }

    private GenericKubernetesResource require(KubernetesClient as, String username, String name) {
        GenericKubernetesResource vm = KubeVirt.of(as, KubeVirt.VM).inNamespace(Identity.namespace(username)).withName(name).get();
        if (vm == null) {
            throw Errors.notFound("VM \"" + name + "\" not found.");
        }
        return vm;
    }

    static VmView view(GenericKubernetesResource vm, GenericKubernetesResource vmi) {
        String status = (String) vm.get("status", "printableStatus");
        String ip = null;
        String node = null;
        if (vmi != null) {
            node = (String) vmi.get("status", "nodeName");
            if (vmi.get("status", "interfaces") instanceof List<?> interfaces && !interfaces.isEmpty()
                    && interfaces.getFirst() instanceof Map<?, ?> nic) {
                ip = (String) nic.get("ipAddress");
            }
        }
        String message = Conditions.find(vm, "Failure")
                .filter(c -> "True".equals(c.get("status")))
                .map(c -> (String) c.get("message"))
                .orElse(null);
        Map<String, String> labels = vm.getMetadata().getLabels() == null ? Map.of() : vm.getMetadata().getLabels();
        return new VmView(
                vm.getMetadata().getName(),
                labels.get(VmSpecBuilder.LABEL_IMAGE),
                (String) vm.get("spec", "instancetype", "name"),
                status == null ? "Provisioning" : status,
                "Running".equals(status),
                ip, node, message,
                vm.getMetadata().getCreationTimestamp());
    }
}
