package com.workshop.loanservice.migration.utility;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentIdAssignerTest {

    private final PaymentIdAssigner assigner = new PaymentIdAssigner();

    @Test
    void seedStyleIdsAreDerived() {
        assertThat(assigner.assign(List.of("PMT-2025110001", "PMT-2025120005"), Set.of()))
                .containsExactly(new PaymentIdAssigner.Assignment("PMT-2025110001", 2025110001L, null),
                        new PaymentIdAssigner.Assignment("PMT-2025120005", 2025120005L, null));
    }

    @Test
    void invalidOrTakenIdsAreGeneratedAboveEveryIdInUseAfterTheDerivedOnes() {
        List<PaymentIdAssigner.Assignment> result = assigner.assign(
                List.of("PAY-ABC", "PMT-012", "PMT-12", "PMT-0", "PMT-1234567890123456789", "PMT-500"), Set.of(500L, 900L));
        assertThat(result).containsExactly(
                new PaymentIdAssigner.Assignment("PMT-012", 12L, null),
                new PaymentIdAssigner.Assignment("PAY-ABC", 901L, PaymentIdAssigner.NOT_NUMERIC),
                new PaymentIdAssigner.Assignment("PMT-12", 902L, PaymentIdAssigner.ID_TAKEN),
                new PaymentIdAssigner.Assignment("PMT-0", 903L, PaymentIdAssigner.OUT_OF_RANGE),
                new PaymentIdAssigner.Assignment("PMT-1234567890123456789", 904L, PaymentIdAssigner.OUT_OF_RANGE),
                new PaymentIdAssigner.Assignment("PMT-500", 905L, PaymentIdAssigner.ID_TAKEN));
    }
}
