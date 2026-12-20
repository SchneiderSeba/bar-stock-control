package com.barstock.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class BusinessClockConfiguration {
    @Bean
    Clock businessClock() {
        return Clock.systemUTC();
    }
}
