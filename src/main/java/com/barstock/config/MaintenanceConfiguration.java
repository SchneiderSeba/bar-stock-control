package com.barstock.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

/** Operator-controlled cutoff: stop every browser/API request except liveness before a database migration. */
@Configuration
public class MaintenanceConfiguration {
    @Bean FilterRegistrationBean<MaintenanceFilter> maintenanceGate(
            @Value("${BARSTOCK_MAINTENANCE:false}") boolean enabled) {
        var registration=new FilterRegistrationBean<>(new MaintenanceFilter(enabled));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
    static final class MaintenanceFilter extends OncePerRequestFilter {
        private final boolean enabled;
        MaintenanceFilter(boolean enabled){this.enabled=enabled;}
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
                throws IOException,ServletException {
            String path=request.getRequestURI().substring(request.getContextPath().length());
            if(!enabled || ("GET".equals(request.getMethod()) && "/api/health".equals(path))) {
                chain.doFilter(request,response);return;
            }
            response.setStatus(503);
            response.setHeader("Cache-Control","no-store");
            response.setHeader("Retry-After","120");
            response.setCharacterEncoding("UTF-8");
            if(path.startsWith("/api/")){
                response.setContentType("application/json");
                response.getWriter().write("{\"message\":\"BarStock en mantenimiento. Inténtalo nuevamente en unos minutos.\"}");
            }else{
                response.setContentType("text/html");
                response.getWriter().write("<!doctype html><html lang=\"es\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>BarStock · Mantenimiento</title><body style=\"font-family:system-ui;background:#171c19;color:#eff4ed;max-width:38rem;margin:12vh auto;padding:24px\"><h1 style=\"color:#a6e66e\">BarStock — Mantenimiento</h1><p>Estamos actualizando el sistema. Volvé a intentarlo en unos minutos.</p></body></html>");
            }
        }
    }
}
