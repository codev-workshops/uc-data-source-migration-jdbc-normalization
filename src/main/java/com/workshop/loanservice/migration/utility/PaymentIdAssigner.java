package com.workshop.loanservice.migration.utility;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DV2: {@code payments.id} is the number in {@code PMT-<digits>} when it is valid and free, otherwise the next
 * number above every ID in use. Derived IDs come first (pass 1), generated ones second (pass 2).
 */
public class PaymentIdAssigner {

    public static final String NOT_NUMERIC = "NOT_NUMERIC";
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";
    public static final String ID_TAKEN = "ID_TAKEN";

    private static final Pattern DERIVABLE = Pattern.compile("PMT-(\\d+)");
    private static final int MAX_DIGITS = 18;

    public record Assignment(String paymentId, long id, String generatedReason) {

        public boolean derived() {
            return generatedReason == null;
        }
    }

    /** {@code paymentIds} in processing order; {@code usedIds} are the IDs already in {@code MODERN.payments}. */
    public List<Assignment> assign(List<String> paymentIds, Set<Long> usedIds) {
        Set<Long> taken = new HashSet<>(usedIds);
        List<Assignment> derived = new ArrayList<>();
        List<String[]> pending = new ArrayList<>();
        for (String paymentId : paymentIds) {
            Matcher matcher = DERIVABLE.matcher(paymentId);
            if (!matcher.matches()) {
                pending.add(new String[] {paymentId, NOT_NUMERIC});
                continue;
            }
            String digits = matcher.group(1);
            long number = digits.length() > MAX_DIGITS ? 0 : Long.parseLong(digits);
            if (number < 1) {
                pending.add(new String[] {paymentId, OUT_OF_RANGE});
            } else if (!taken.add(number)) {
                pending.add(new String[] {paymentId, ID_TAKEN});
            } else {
                derived.add(new Assignment(paymentId, number, null));
            }
        }
        long next = taken.stream().mapToLong(Long::longValue).max().orElse(0) + 1;
        List<Assignment> result = new ArrayList<>(derived);
        for (String[] row : pending) {
            result.add(new Assignment(row[0], next++, row[1]));
        }
        return result;
    }
}
