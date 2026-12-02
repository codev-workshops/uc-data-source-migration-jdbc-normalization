package com.workshop.loanservice.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateSettings;
import org.springframework.boot.autoconfigure.orm.jpa.JpaProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.util.Map;

/**
 * The primary persistence unit: the typed {@code MODERN} schema, created by Flyway (proposal section 4.3).
 * Hibernate validates the tables in {@code modern} and {@code migration} mode only, so {@code mode=legacy}
 * never depends on the modern schema; {@code app.datasource.modern.ddl-auto} overrides that choice.
 */
@Configuration
@EnableJpaRepositories(basePackages = "com.workshop.loanservice.repository",
        entityManagerFactoryRef = "entityManagerFactory", transactionManagerRef = "transactionManager")
public class DataSourceConfig {

    public static final String SCHEMA = "MODERN";

    @Bean
    @Primary
    @ConfigurationProperties("spring.datasource")
    public DataSourceProperties dataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    @Primary
    public DataSource dataSource(DataSourceProperties dataSourceProperties) {
        return dataSourceProperties.initializeDataSourceBuilder().build();
    }

    @Bean
    @Primary
    public LocalContainerEntityManagerFactoryBean entityManagerFactory(
            EntityManagerFactoryBuilder builder, DataSource dataSource, JpaProperties jpaProperties,
            HibernateProperties hibernateProperties, LoanServiceProperties loanServiceProperties,
            @Value("${app.datasource.modern.ddl-auto:}") String ddlAutoOverride) {
        Map<String, Object> properties = hibernateProperties.determineHibernateProperties(
                jpaProperties.getProperties(), new HibernateSettings());
        properties.put("hibernate.default_schema", SCHEMA);
        properties.put("hibernate.hbm2ddl.auto", ddlAuto(loanServiceProperties.mode(), ddlAutoOverride));
        return builder.dataSource(dataSource)
                .packages("com.workshop.loanservice.entity")
                .persistenceUnit("modern")
                .properties(properties)
                .build();
    }

    @Bean
    @Primary
    public JpaTransactionManager transactionManager(@Qualifier("entityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    static String ddlAuto(LoanServiceMode mode, String override) {
        if (override != null && !override.isBlank()) {
            return override;
        }
        return mode == LoanServiceMode.LEGACY ? "none" : "validate";
    }
}
