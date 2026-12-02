package com.workshop.loanservice.regression;

import com.workshop.loanservice.controller.BorrowerController;
import com.workshop.loanservice.controller.LoanController;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** Task 4: the golden cases cover every endpoint, with a known and an unknown id for each templated one. */
class EndpointCoverageTest {

    static List<String> endpoints() {
        List<String> endpoints = new ArrayList<>();
        for (Class<?> controller : List.of(LoanController.class, BorrowerController.class)) {
            String base = controller.getAnnotation(RequestMapping.class).value()[0];
            for (Method method : controller.getDeclaredMethods()) {
                GetMapping get = method.getAnnotation(GetMapping.class);
                if (get != null) {
                    endpoints.add(base + (get.value().length == 0 ? "" : get.value()[0]));
                }
            }
        }
        return endpoints;
    }

    @Test
    void everyEndpointHasGoldenCases() {
        Map<String, List<String>> casesByEndpoint = new TreeMap<>();
        endpoints().forEach(e -> casesByEndpoint.put(e, new ArrayList<>()));
        for (ApiCase apiCase : ApiCaseCatalog.all()) {
            List<String> matching = endpoints().stream()
                    .filter(e -> apiCase.path().matches(e.replaceAll("\\{[^}]+}", "[^/]+")))
                    .toList();
            assertThat(matching).as("endpoint of %s", apiCase.name()).hasSize(1);
            casesByEndpoint.get(matching.get(0)).add(apiCase.path());
        }
        assertThat(casesByEndpoint).hasSize(5);
        casesByEndpoint.forEach((endpoint, paths) -> {
            assertThat(paths).as(endpoint).isNotEmpty();
            if (endpoint.contains("{")) {
                assertThat(paths).as(endpoint + " known and unknown id")
                        .anyMatch(p -> !p.contains("DOES-NOT-EXIST")).anyMatch(p -> p.contains("DOES-NOT-EXIST"));
            }
        });
    }
}
