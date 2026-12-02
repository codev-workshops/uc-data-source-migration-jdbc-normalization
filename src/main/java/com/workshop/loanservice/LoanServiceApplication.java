package com.workshop.loanservice;

import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.stream.Stream;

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
     * The migration process fills an empty MODERN schema and restores a damaged one, so the empty-modern guard and the
     * Hibernate schema validation are off there; {@code --migrate} checks the schema version itself.
     */
    public static String[] withMigrationEnabled(String[] args) {
        return Stream.concat(Arrays.stream(args),
                Stream.of("--app.migration.enabled=true", "--app.loan-service.fail-on-empty-modern=false",
                        "--app.datasource.modern.ddl-auto=none"))
                .toArray(String[]::new);
    }
}
