package fr.polycloud.users;

import io.fabric8.kubernetes.api.model.Quantity;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Quota d'un utilisateur, fixé par l'administrateur. Il devient un ResourceQuota :
 * c'est Kubernetes qui l'applique.
 *
 * @param vms     nombre de machines virtuelles
 * @param pods    nombre de pods (une VM en consomme un, plus un le temps de copier son disque)
 * @param cpu     processeur demandé, ex. "4" ou "500m"
 * @param memory  mémoire demandée, ex. "4Gi"
 * @param storage stockage des volumes, ex. "20Gi"
 * @param gpus    nombre de GPU (0 : aucun)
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

    /** @return un message d'erreur lisible, ou null si le quota est valide. */
    public String validate() {
        if (vms < 0 || pods < 0 || gpus < 0) {
            return "Les nombres de VM, de pods et de GPU doivent être positifs.";
        }
        for (var entry : Map.of("processeur", cpu, "mémoire", memory, "stockage", storage).entrySet()) {
            try {
                if (entry.getValue() == null || Quantity.parse(entry.getValue()).getNumericalAmount().signum() < 0) {
                    return "Valeur de " + entry.getKey() + " invalide.";
                }
            } catch (IllegalArgumentException e) {
                return "Valeur de " + entry.getKey() + " invalide : « " + entry.getValue() + " » (ex. 4, 500m, 4Gi).";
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
