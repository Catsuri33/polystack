package fr.polystack.vms;

import fr.polystack.catalog.Catalog;
import fr.polystack.users.Quota;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.ResourceQuota;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Checks that a VM fits in the quota before creating it, to give a clear message.
 * Kubernetes remains the arbiter: without this check, the refusal would come later,
 * when the VM's pod is created, and would only be visible in an event.
 */
public final class QuotaCheck {

    /** Memory overhead of a virt-launcher pod (QEMU, libvirt), generously estimated. */
    static final Quantity LAUNCHER_OVERHEAD = new Quantity("300Mi");

    private QuotaCheck() {
    }

    /** @return an error message, or null if the VM fits in the quota. */
    public static String check(ResourceQuota rq, int existingVms, Catalog.Flavor flavor) {
        if (rq == null || rq.getSpec() == null || rq.getSpec().getHard() == null) {
            return null;
        }
        Map<String, Quantity> hard = rq.getSpec().getHard();
        Map<String, Quantity> used = rq.getStatus() != null && rq.getStatus().getUsed() != null ? rq.getStatus().getUsed() : Map.of();

        BigDecimal vmsUsed = max(amount(used.get(Quota.VMS)), BigDecimal.valueOf(existingVms));
        if (exceeds(vmsUsed, BigDecimal.ONE, hard.get(Quota.VMS))) {
            return "VM quota reached: %s of %s. Delete a VM or ask for a larger quota."
                    .formatted(vmsUsed.toPlainString(), hard.get(Quota.VMS));
        }
        if (exceeds(amount(used.get(Quota.PODS)), BigDecimal.ONE, hard.get(Quota.PODS))) {
            return "Pod quota reached (%s of %s): a VM needs one pod.".formatted(used.get(Quota.PODS), hard.get(Quota.PODS));
        }
        BigDecimal memory = flavor.memoryQuantity().getNumericalAmount().add(LAUNCHER_OVERHEAD.getNumericalAmount());
        if (exceeds(amount(used.get(Quota.MEMORY)), memory, hard.get(Quota.MEMORY))) {
            return "Not enough memory quota: flavor %s requests %s (+ %s to run the VM), %s left."
                    .formatted(flavor.name(), flavor.memory(), LAUNCHER_OVERHEAD, remaining(hard.get(Quota.MEMORY), used.get(Quota.MEMORY)));
        }
        BigDecimal disk = new Quantity(VmSpecBuilder.DISK_SIZE).getNumericalAmount();
        if (exceeds(amount(used.get(Quota.STORAGE)), disk, hard.get(Quota.STORAGE))) {
            return "Not enough storage quota: a VM disk is %s, %s left."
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

    /** What is left, in readable Mi or Gi. */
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
