package com.barstock.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

/** Exact internal machine endpoint; no cookie authorization, tenant scope or database calls. */
@Component @Order(Ordered.HIGHEST_PRECEDENCE+5)
public final class TelemetryReadFilter extends OncePerRequestFilter {
    private final MyAdminTelemetry telemetry;private final ObjectMapper json;private final EmailTelemetryRelay relay;
    public TelemetryReadFilter(MyAdminTelemetry telemetry,ObjectMapper json,EmailTelemetryRelay relay){this.telemetry=telemetry;this.json=json;this.relay=relay;}
    @Override protected boolean shouldNotFilter(HttpServletRequest request){
        return !java.util.Set.of("/internal/telemetry","/internal/telemetry/email-service").contains(request.getRequestURI().substring(request.getContextPath().length()));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException{
        response.setHeader("Cache-Control","private, no-store");
        response.setHeader("X-Content-Type-Options","nosniff");
        boolean email=request.getRequestURI().endsWith("/email-service");
        if(!(email?relay.enabled():telemetry.enabled())||!"GET".equals(request.getMethod())||request.getQueryString()!=null){response.setStatus(404);return;}
        if(email){
            if(!relay.authorized(request.getHeader("Authorization"))){response.setStatus(401);return;}
            var sample=relay.read();if(sample==null){response.setStatus(503);return;}
            response.setStatus(200);response.setContentType("application/json");json.writeValue(response.getOutputStream(),sample);return;
        }
        if(!telemetry.authorized(request.getHeader("Authorization"))){response.setStatus(401);return;}
        response.setStatus(200);response.setContentType("application/json");json.writeValue(response.getOutputStream(),telemetry.snapshot());
    }
}
