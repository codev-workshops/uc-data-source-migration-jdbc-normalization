package com.workshop.loanservice;

import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@SpringBootApplication
public class LoanServiceApplication {

    public static void main(String[] args) {
        if (Arrays.asList(args).contains("--migrate")) {
            System.exit(runMigration(args));
        }
        SpringApplication.run(LoanServiceApplication.class, args);
    }

    /** Runs {@code --migrate}; exits 1 when the build has no migration utility, so a removed package never looks like success. */
    public static int runMigration(String[] args) {
        ConfigurableApplicationContext context = migrationApplication().run(withMigrationEnabled(args));
        if (!context.containsBean("migrationRunner")) {
            LoggerFactory.getLogger(LoanServiceApplication.class)
                    .error("--migrate: this build has no migration utility; nothing was migrated");
            SpringApplication.exit(context);
            return 1;
        }
        return SpringApplication.exit(context);
    }

    /** The separate {@code --migrate} utility process: same jar, no web server. */
    public static SpringApplicationBuilder migrationApplication() {
        return new SpringApplicationBuilder(LoanServiceApplication.class).web(WebApplicationType.NONE);
    }

    /**
     * The migration process fills an empty MODERN schema, so the empty-modern guard is off there. A restore must also
     * work on a damaged MODERN schema, so it skips the Hibernate schema validation unless the operator set ddl-auto.
     */
    public static String[] withMigrationEnabled(String[] args) {
        List<String> all = new ArrayList<>(Arrays.asList(args));
        all.add("--app.migration.enabled=true");
        all.add("--app.loan-service.fail-on-empty-modern=false");
        if (given(args, "app.backup.restore-from") && !given(args, "app.datasource.modern.ddl-auto")) {
            all.add("--app.datasource.modern.ddl-auto=none");
        }
        return all.toArray(String[]::new);
    }

    private static boolean given(String[] args, String property) {
        return Arrays.stream(args).anyMatch(a -> a.equals("--" + property) || a.startsWith("--" + property + "="));
    }
}
