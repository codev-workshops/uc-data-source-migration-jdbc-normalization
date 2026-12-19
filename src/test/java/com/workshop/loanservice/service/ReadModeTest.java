package com.workshop.loanservice.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReadModeTest {

    @Test
    void parsesCaseInsensitivelyAndTrims() {
        assertThat(ReadMode.parse(" shadow ")).isEqualTo(ReadMode.SHADOW);
        assertThat(ReadMode.parse("Legacy")).isEqualTo(ReadMode.LEGACY);
    }

    @Test
    void rejectsUnknownAndNull() {
        assertThatThrownBy(() -> ReadMode.parse("dual"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("[modern, legacy, shadow]");
        assertThatThrownBy(() -> ReadMode.parse(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
