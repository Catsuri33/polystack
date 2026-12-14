package fr.polystack.vms;

import fr.polystack.catalog.Catalog;
import fr.polystack.users.Quota;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Vérifie avant de créer une VM qu'elle tient dans le quota, pour donner un message clair.
 * Kubernetes reste l'arbitre : sans cette vérification, le refus tomberait plus tard,
 * à la création du pod de la VM, et ne serait visible que dans un événement.
 */
public final class QuotaCheck {

    /** Surcoût mémoire d'un pod virt-launcher (QEMU, libvirt), estimé large. */
    static final Quantity LAUNCHER_OVERHEAD = new Quantity("300Mi");

    private QuotaCheck() {
    }

    /** @return un message d'erreur, ou null si la VM tient dans le quota. */
    public static String check(ResourceQuota rq, int existingVms, Catalog.Flavor flavor) {
        if (rq == null || rq.getSpec() == null || rq.getSpec().getHard() == null) {
            return null;
        }
        Map<String, Quantity> hard = rq.getSpec().getHard();
        Map<String, Quantity> used = rq.getStatus() != null && rq.getStatus().getUsed() != null ? rq.getStatus().getUsed() : Map.of();

        BigDecimal vmsUsed = max(amount(used.get(Quota.VMS)), BigDecimal.valueOf(existingVms));
        if (exceeds(vmsUsed, BigDecimal.ONE, hard.get(Quota.VMS))) {
            return "Quota de VM atteint : %s sur %s. Supprimez une VM ou demandez un quota plus grand."
                    .formatted(vmsUsed.toPlainString(), hard.get(Quota.VMS));
        }
        if (exceeds(amount(used.get(Quota.PODS)), BigDecimal.ONE, hard.get(Quota.PODS))) {
            return "Quota de pods atteint (%s sur %s) : une VM a besoin d'un pod.".formatted(used.get(Quota.PODS), hard.get(Quota.PODS));
        }
        BigDecimal memory = flavor.memoryQuantity().getNumericalAmount().add(LAUNCHER_OVERHEAD.getNumericalAmount());
        if (exceeds(amount(used.get(Quota.MEMORY)), memory, hard.get(Quota.MEMORY))) {
            return "Quota mémoire insuffisant : le gabarit %s demande %s (+ %s pour faire tourner la VM), il reste %s."
                    .formatted(flavor.name(), flavor.memory(), LAUNCHER_OVERHEAD, remaining(hard.get(Quota.MEMORY), used.get(Quota.MEMORY)));
        }
        BigDecimal disk = new Quantity(VmSpecBuilder.DISK_SIZE).getNumericalAmount();
        if (exceeds(amount(used.get(Quota.STORAGE)), disk, hard.get(Quota.STORAGE))) {
            return "Quota de stockage insuffisant : le disque d'une VM fait %s, il reste %s."
                    .formatted(VmSpecBuilder.DISK_SIZE, remaining(hard.get(Quota.STORAGE), used.get(Quota.STORAGE)));
        }
        return null;
    }

    private static boolean exceeds(BigDecimal used, BigDecimal requested, Quantity hard) {
        return hard != null && used.add(requested).compareTo(hard.getNumericalAmount()) > 0;
    }

    private static BigDecimal amount(Quantity q) {
        return q == null ? BigDecimal.ZERO : q.getNumericalAmount();
    }

    private static BigDecimal max(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    /** Reste disponible, en Mi ou Gi lisibles. */
    static String remaining(Quantity hard, Quantity used) {
        BigDecimal left = amount(hard).subtract(amount(used)).max(BigDecimal.ZERO);
        BigDecimal gi = BigDecimal.valueOf(1L << 30);
        BigDecimal mi = BigDecimal.valueOf(1L << 20);
        if (left.compareTo(gi) >= 0) {
            return left.divide(gi, 1, RoundingMode.DOWN).stripTrailingZeros().toPlainString() + "Gi";
        }
        return left.divide(mi, 0, RoundingMode.DOWN).toPlainString() + "Mi";
    }
}
