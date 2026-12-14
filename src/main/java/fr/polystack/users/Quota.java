package fr.polystack.users;

import io.fabric8.kubernetes.api.model.Quantity;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A user's quota, set by the administrator. It becomes a ResourceQuota:
 * Kubernetes enforces it.
 *
 * @param vms     number of virtual machines
 * @param pods    number of pods (a VM uses one, plus one while its disk is copied)
 * @param cpu     requested CPU, e.g. "4" or "500m"
 * @param memory  requested memory, e.g. "4Gi"
 * @param storage volume storage, e.g. "20Gi"
 * @param gpus    number of GPUs (0: none)
 */
public record Quota(int vms, int pods, String cpu, String memory, String storage, int gpus) {

    public static final String VMS = "count/virtualmachines.kubevirt.io";
    public static final String PODS = "pods";
    public static final String CPU = "requests.cpu";
    public static final String MEMORY = "requests.memory";
    public static final String STORAGE = "requests.storage";
    public static final String GPUS = "requests.nvidia.com/gpu";

    public static Quota defaults() {
        return new Quota(2, 10, "4", "4Gi", "20Gi", 0);
    }

    /** @return a readable error message, or null if the quota is valid. */
    public String validate() {
        if (vms < 0 || pods < 0 || gpus < 0) {
            return "The numbers of VMs, pods and GPUs must be positive.";
        }
        for (var entry : Map.of("CPU", cpu, "memory", memory, "storage", storage).entrySet()) {
            try {
                if (entry.getValue() == null || Quantity.parse(entry.getValue()).getNumericalAmount().signum() < 0) {
                    return "Invalid " + entry.getKey() + " value.";
                }
            } catch (IllegalArgumentException e) {
                return "Invalid " + entry.getKey() + " value: \"" + entry.getValue() + "\" (e.g. 4, 500m, 4Gi).";
            }
        }
        return null;
    }

    public Map<String, Quantity> toHard() {
        Map<String, Quantity> hard = new LinkedHashMap<>();
        hard.put(VMS, new Quantity(String.valueOf(vms)));
        hard.put(PODS, new Quantity(String.valueOf(pods)));
        hard.put(CPU, new Quantity(cpu));
        hard.put(MEMORY, new Quantity(memory));
        hard.put(STORAGE, new Quantity(storage));
        hard.put(GPUS, new Quantity(String.valueOf(gpus)));
        return hard;
    }

    public static Quota fromHard(Map<String, Quantity> hard) {
        return new Quota(
                intValue(hard.get(VMS)), intValue(hard.get(PODS)),
                text(hard.get(CPU)), text(hard.get(MEMORY)), text(hard.get(STORAGE)),
                intValue(hard.get(GPUS)));
    }

    private static int intValue(Quantity q) {
        return q == null ? 0 : q.getNumericalAmount().intValue();
    }

    private static String text(Quantity q) {
        return q == null ? null : q.toString();
    }
}
