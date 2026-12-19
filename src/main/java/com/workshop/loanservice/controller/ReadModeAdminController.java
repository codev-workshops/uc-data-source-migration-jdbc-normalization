package com.workshop.loanservice.controller;

import com.workshop.loanservice.service.ReadMode;
import com.workshop.loanservice.service.ReadModeHolder;
import com.workshop.loanservice.service.ShadowReadComparator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runtime switch for the dual-read feature flag. Enabled by
 * {@code loanservice.read-mode.admin-enabled=true}. Unauthenticated: workshop use only.
 */
@RestController
@RequestMapping("/admin/read-mode")
@ConditionalOnProperty(name = "loanservice.read-mode.admin-enabled", havingValue = "true")
public class ReadModeAdminController {

    private final ReadModeHolder readMode;
    private final ShadowReadComparator shadow;

    public ReadModeAdminController(ReadModeHolder readMode, ShadowReadComparator shadow) {
        this.readMode = readMode;
        this.shadow = shadow;
    }

    @GetMapping
    public Map<String, Object> current() {
        return state();
    }

    @PutMapping
    public ResponseEntity<Map<String, Object>> change(@RequestParam("mode") String mode) {
        ReadMode newMode;
        try {
            newMode = ReadMode.parse(mode);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        readMode.set(newMode);
        return ResponseEntity.ok(state());
    }

    @DeleteMapping("/shadow-stats")
    public Map<String, Object> resetShadowStats() {
        shadow.reset();
        return state();
    }

    private Map<String, Object> state() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mode", readMode.get());
        body.put("shadow", shadow.stats());
        return body;
    }
}
