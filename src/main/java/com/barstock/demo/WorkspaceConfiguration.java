package com.barstock.demo;

import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WorkspaceConfiguration {
    @Bean WorkspaceDataSource dataSource(DataSourceProperties properties) {
        return new WorkspaceDataSource(properties);
    }
}
