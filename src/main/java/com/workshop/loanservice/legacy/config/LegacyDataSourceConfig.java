package com.workshop.loanservice.legacy.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateSettings;
import org.springframework.boot.autoconfigure.orm.jpa.JpaProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.util.Map;

/**
 * The legacy persistence unit: the unchanged CDW tables in the {@code LEGACY} schema, read only
 * (proposal section 4.3). Replaces Boot's single auto-configured data source; logic is untouched (R2).
 */
@Deprecated
@Configuration
@EnableJpaRepositories(basePackages = "com.workshop.loanservice.legacy.repository",
        entityManagerFactoryRef = "legacyEntityManagerFactory", transactionManagerRef = "legacyTransactionManager")
public class LegacyDataSourceConfig {

    public static final String SCHEMA = "LEGACY";

    @Bean
    @ConfigurationProperties("app.datasource.legacy")
    public DataSourceProperties legacyDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource legacyDataSource(@Qualifier("legacyDataSourceProperties") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().build();
    }

    @Bean
    public LegacySeedInitializer legacySeedInitializer(@Qualifier("legacyDataSource") DataSource legacyDataSource) {
        return new LegacySeedInitializer(legacyDataSource, SCHEMA);
    }

    @Bean
    public LocalContainerEntityManagerFactoryBean legacyEntityManagerFactory(
            EntityManagerFactoryBuilder builder, @Qualifier("legacyDataSource") DataSource legacyDataSource,
            JpaProperties jpaProperties, HibernateProperties hibernateProperties) {
        Map<String, Object> properties = hibernateProperties.determineHibernateProperties(
                jpaProperties.getProperties(), new HibernateSettings());
        properties.put("hibernate.default_schema", SCHEMA);
        properties.put("hibernate.hbm2ddl.auto", "none");
        return builder.dataSource(legacyDataSource)
                .packages("com.workshop.loanservice.legacy.entity")
                .persistenceUnit("legacy")
                .properties(properties)
                .build();
    }

    @Bean
    public JpaTransactionManager legacyTransactionManager(
            @Qualifier("legacyEntityManagerFactory") EntityManagerFactory legacyEntityManagerFactory) {
        return new JpaTransactionManager(legacyEntityManagerFactory);
    }
}
