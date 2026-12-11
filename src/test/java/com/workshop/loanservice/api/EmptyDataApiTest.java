package com.workshop.loanservice.api;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Empty result sets: lists return [] and lookups 404 when a datasource has no rows. */
class EmptyDataApiTest {

    abstract static class EmptyCases {
        @Autowired
        MockMvc mvc;

        @Test
        void listsAreEmpty() throws Exception {
            mvc.perform(get("/api/loans")).andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get("/api/borrowers")).andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get("/api/loans/LN-2019-00142/payments")).andExpect(status().isOk())
                    .andExpect(content().json("[]"));
        }

        @Test
        void lookupsReturn404() throws Exception {
            mvc.perform(get("/api/loans/LN-2019-00142")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
            mvc.perform(get("/api/borrowers/B-10001")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
        }
    }

    @Nested
    @SpringBootTest(properties = {"app.datasource.mode=legacy",
            "spring.sql.init.data-locations=optional:classpath:no-seed-data.sql"})
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class LegacyWithoutSeedData extends EmptyCases {
    }

    @Nested
    @SpringBootTest(properties = "app.datasource.mode=modern")
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class ModernBeforeMigration extends EmptyCases {
    }
}
