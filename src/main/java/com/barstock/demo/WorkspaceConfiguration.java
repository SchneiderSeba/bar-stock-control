package com.barstock.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.sql.SQLException;

@Configuration
public class WorkspaceConfiguration {
    @Bean WorkspaceDataSource dataSource(DataSourceProperties properties,
            @Value("${barstock.schema.versioned:false}") boolean versioned, @Value("${barstock.multitenant:false}") boolean multitenant) throws SQLException {
        var source = new WorkspaceDataSource(properties, versioned, multitenant);
        try {
            source.initialize();
            return source;
        } catch (RuntimeException | SQLException e) {
            source.close();
            throw e;
        }
    }

    @Bean HibernatePropertiesCustomizer versionedValidation(
            @Value("${barstock.schema.versioned:false}") boolean versioned,@Value("${barstock.multitenant:false}") boolean multitenant) {
        return properties -> {
            if (versioned || multitenant) properties.put("hibernate.hbm2ddl.auto", "validate");
        };
    }
}
