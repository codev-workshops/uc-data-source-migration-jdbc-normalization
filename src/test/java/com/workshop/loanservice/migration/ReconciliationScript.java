package com.workshop.loanservice.migration;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits reconciliation/reconciliation.sql into its "-- @check <id> <kind>" blocks. */
public final class ReconciliationScript {

    private static final String SCRIPT = "reconciliation/reconciliation.sql";
    private static final Pattern BLOCK_HEADER =
            Pattern.compile("(?m)^-- @check (\\S+) (CHECK|SUMMARY|INFO)\\s*$");

    public record Block(String id, String kind, String sql) {
        public boolean isCheck() {
            return kind.equals("CHECK");
        }
    }

    private ReconciliationScript() {
    }

    public static Map<String, Block> load() {
        String script;
        try (InputStream in = new ClassPathResource(SCRIPT).getInputStream()) {
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, Block> blocks = new LinkedHashMap<>();
        Matcher m = BLOCK_HEADER.matcher(script);
        int start = -1;
        String id = null;
        String kind = null;
        while (true) {
            boolean found = m.find();
            if (id != null) {
                String body = script.substring(start, found ? m.start() : script.length()).strip();
                if (body.endsWith(";")) {
                    body = body.substring(0, body.length() - 1);
                }
                if (body.contains(";")) {
                    throw new IllegalStateException(id + " must contain exactly one statement");
                }
                if (blocks.put(id, new Block(id, kind, body)) != null) {
                    throw new IllegalStateException("duplicate block " + id);
                }
            }
            if (!found) {
                return blocks;
            }
            id = m.group(1);
            kind = m.group(2);
            start = m.end();
        }
    }
}
