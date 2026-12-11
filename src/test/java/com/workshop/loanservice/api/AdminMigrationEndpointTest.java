package com.workshop.loanservice.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.migration.admin-endpoint-enabled=true", "app.datasource.mode=modern"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminMigrationEndpointTest {

    @Autowired
    MockMvc mvc;

    @Test
    void migrateEndpointMigratesAndReconciles() throws Exception {
        mvc.perform(get("/api/loans/LN-2019-00142")).andExpect(status().isNotFound());

        mvc.perform(post("/api/admin/migrate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliation.passed").value(true))
                .andExpect(jsonPath("$.reconciliation.fullMatch").value(true));

        mvc.perform(get("/api/loans/LN-2019-00142")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Active"));
    }

    @Test
    void openApiDocsArePublished() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans']").exists())
                .andExpect(jsonPath("$.paths['/api/loans/{loanId}/payments']").exists())
                .andExpect(jsonPath("$.paths['/api/borrowers/{id}'].get.responses['404']").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
