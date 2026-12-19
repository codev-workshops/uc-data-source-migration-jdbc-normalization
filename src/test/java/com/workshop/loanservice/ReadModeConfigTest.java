package com.workshop.loanservice;

import com.workshop.loanservice.service.ReadMode;
import com.workshop.loanservice.service.ReadModeHolder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The startup read mode comes from {@code loanservice.read-mode}, and the admin endpoint
 * does not exist when {@code loanservice.read-mode.admin-enabled} is false.
 */
@SpringBootTest(properties = {
        "loanservice.read-mode=legacy",
        "loanservice.read-mode.admin-enabled=false"
})
@AutoConfigureMockMvc
class ReadModeConfigTest {

    @Autowired
    private ReadModeHolder readMode;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void startupModeComesFromProperty() {
        assertThat(readMode.get()).isEqualTo(ReadMode.LEGACY);
    }

    @Test
    void adminEndpointIsAbsentWhenDisabled() throws Exception {
        mockMvc.perform(put("/admin/read-mode").param("mode", "modern"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/admin/read-mode"))
                .andExpect(status().isNotFound());
        assertThat(readMode.get()).isEqualTo(ReadMode.LEGACY);
    }
}
