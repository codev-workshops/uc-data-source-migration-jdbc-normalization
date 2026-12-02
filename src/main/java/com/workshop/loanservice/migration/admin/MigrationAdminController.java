package com.workshop.loanservice.migration.admin;

import com.workshop.loanservice.migration.parallelrun.MigrationRoute;
import com.workshop.loanservice.migration.parallelrun.MigrationRouteHolder;
import com.workshop.loanservice.migration.parallelrun.ParallelRunMetrics;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Runtime switch and admin page, admin port only (section 4.8). A GET never changes state. */
@RestController
@RequestMapping("/admin")
@ConditionalOnExpression("'${app.loan-service.mode:legacy}' == 'migration' and ${app.loan-service.runtime-switch.enabled:false}")
public class MigrationAdminController {

    private final MigrationRouteHolder routes;
    private final ParallelRunMetrics metrics;
    private final IntegrityCheckRunner integrity;
    private final AdminAudit audit;

    public MigrationAdminController(MigrationRouteHolder routes, ParallelRunMetrics metrics,
                                    IntegrityCheckRunner integrity, AdminAudit audit) {
        this.routes = routes;
        this.metrics = metrics;
        this.integrity = integrity;
        this.audit = audit;
    }

    @GetMapping(value = "/admin.html", produces = MediaType.TEXT_HTML_VALUE)
    public String page() throws IOException {
        return new ClassPathResource("migration/admin.html").getContentAsString(StandardCharsets.UTF_8);
    }

    @GetMapping("/loan-service/route")
    public Map<String, Object> route() {
        return Map.of("route", routes.get(), "routes", MigrationRoute.values());
    }

    @PostMapping("/loan-service/route")
    public Map<String, Object> setRoute(@RequestParam MigrationRoute route, HttpServletRequest request) {
        MigrationRoute previous = routes.set(route);
        audit.record("ROUTE_CHANGE", previous, route, request.getRemoteAddr(), "OK");
        return route();
    }

    @GetMapping("/loan-service/metrics")
    public Map<String, Object> metrics() {
        return Map.of("mismatches", metrics.mismatches(), "errors", metrics.errors(), "byRoute", metrics.snapshot());
    }

    @PostMapping("/loan-service/metrics/reset")
    public Map<String, Object> resetMetrics(HttpServletRequest request) {
        metrics.reset();
        audit.record("METRICS_RESET", null, null, request.getRemoteAddr(), "OK");
        return metrics();
    }

    @GetMapping("/integrity")
    public ResponseEntity<Map<String, Object>> lastIntegrity() {
        Map<String, Object> last = integrity.last();
        return last == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(last);
    }

    @PostMapping("/integrity/run")
    public ResponseEntity<Map<String, Object>> runIntegrity(HttpServletRequest request) {
        Map<String, Object> result = integrity.run();
        if (result == null) {
            audit.record("INTEGRITY_RUN", null, null, request.getRemoteAddr(), "409 already running");
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        audit.record("INTEGRITY_RUN", null, null, request.getRemoteAddr(), "passed=" + result.get("passed"));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/audit")
    public List<String> recentAudit() {
        return audit.recent();
    }
}
