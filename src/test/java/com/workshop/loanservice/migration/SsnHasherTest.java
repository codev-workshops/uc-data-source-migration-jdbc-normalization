package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsnHasherTest {

    @Test
    void hashesWithKeyedHmacAndNeverStoresTheRawValue() {
        SsnHasher hasher = LegacyFixtures.hasher();
        String hash = hasher.hash("ENC_XXX_001");
        assertThat(hash).startsWith(SsnHasher.PREFIX).doesNotContain("ENC_XXX_001")
                .hasSize(SsnHasher.PREFIX.length() + 64);
        assertThat(hasher.hash(" ENC_XXX_001 ")).isEqualTo(hash);
        assertThat(hasher.hash("ENC_XXX_002")).isNotEqualTo(hash);
    }

    @Test
    void differentKeysProduceDifferentHashes() {
        AppProperties other = new AppProperties();
        other.getMigration().setSsnHashKey("another-key");
        assertThat(new SsnHasher(other).hash("ENC_XXX_001")).isNotEqualTo(LegacyFixtures.hasher().hash("ENC_XXX_001"));
    }

    @Test
    void rejectsBlankKey() {
        AppProperties properties = new AppProperties();
        properties.getMigration().setSsnHashKey(" ");
        assertThatThrownBy(() -> new SsnHasher(properties)).isInstanceOf(IllegalStateException.class);
    }
}
