package com.workshop.loanservice.config;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.init.DataSourceScriptDatabaseInitializer;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.List;

/** Modern normalized datasource ({@code app.datasource.modern.*}), initialized from schema-modern.sql. */
@Configuration
@EnableJpaRepositories(
        basePackages = "com.workshop.loanservice.repository.modern",
        entityManagerFactoryRef = "modernEntityManagerFactory",
        transactionManagerRef = "modernTransactionManager")
public class ModernDataSourceConfig {

    public static final String TRANSACTION_MANAGER = "modernTransactionManager";
    public static final String PERSISTENCE_UNIT = "modern";

    @Bean
    @ConfigurationProperties("app.datasource.modern")
    public DataSourceProperties modernDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    @ConfigurationProperties("app.datasource.modern.hikari")
    public HikariDataSource modernDataSource(
            @Qualifier("modernDataSourceProperties") DataSourceProperties properties) {
        HikariDataSource dataSource = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        dataSource.setPoolName("modern-pool");
        return dataSource;
    }

    @Bean
    public DataSourceScriptDatabaseInitializer modernDataSourceInitializer(
            @Qualifier("modernDataSource") DataSource dataSource) {
        DatabaseInitializationSettings settings = new DatabaseInitializationSettings();
        settings.setSchemaLocations(List.of("classpath:schema-modern.sql"));
        settings.setMode(DatabaseInitializationMode.ALWAYS);
        return new DataSourceScriptDatabaseInitializer(dataSource, settings);
    }

    @Bean
    public LocalContainerEntityManagerFactoryBean modernEntityManagerFactory(
            EntityManagerFactoryBuilder builder, @Qualifier("modernDataSource") DataSource dataSource) {
        return builder.dataSource(dataSource)
                .packages("com.workshop.loanservice.entity.modern")
                .persistenceUnit(PERSISTENCE_UNIT)
                .build();
    }

    @Bean
    public PlatformTransactionManager modernTransactionManager(
            @Qualifier("modernEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    /** Plain-SQL access to the modern schema for reconciliation queries (counts, sums, orphan checks). */
    @Bean
    public JdbcTemplate modernJdbcTemplate(@Qualifier("modernDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }
}
