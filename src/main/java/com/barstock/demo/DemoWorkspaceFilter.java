package com.barstock.demo;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.sql.SQLException;
import java.util.regex.Pattern;

/** Installed after Spring Security has authorized the real account and checked CSRF. */
public final class DemoWorkspaceFilter extends OncePerRequestFilter {
    private static final String CONTROL = "/api/admin/test-data";
    private static final Pattern BUSINESS_PATH = Pattern.compile(
        "/api/(?:dashboard|products(?:/.*)?|suppliers(?:/.*)?|invoices(?:/.*)?|recipes(?:/.*)?|sales-reports(?:/.*)?|tips/.*|general/.*|purchase-orders(?:/.*)?|locations(?:/.*)?|admin/users)");
    private static final Pattern DIRECT_ASSET = Pattern.compile("/api/(?:products/\\d+/image|sales-reports/\\d+/file|purchase-orders/[a-f0-9-]+/documents/(?:pdf|csv))");
    private final WorkspaceDataSource dataSource;

    public DemoWorkspaceFilter(WorkspaceDataSource dataSource) { this.dataSource = dataSource; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var path = request.getRequestURI().substring(request.getContextPath().length());
        boolean control = path.equals(CONTROL) || path.equals(CONTROL + "/");
        boolean asset = DIRECT_ASSET.matcher(path).matches()
            && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
            && "1".equals(request.getParameter("barstockDemo"));
        var selection = request.getHeader("X-BarStock-Workspace");
        if (selection != null && !selection.equals("demo")) {
            response.sendError(400, "Área de trabajo no reconocida");
            return;
        }
        if (!control && !asset && selection == null) {
            chain.doFilter(request, response);
            return;
        }
        var user = SecurityContextHolder.getContext().getAuthentication();
        if (user == null || user.getAuthorities().stream().noneMatch(a -> java.util.Set.of("ROLE_ADMIN","ROLE_COMPANY_ADMIN","ROLE_MASTER").contains(a.getAuthority()))
                || (!control && !BUSINESS_PATH.matcher(path).matches())) {
            response.sendError(403, "Área de prueba reservada para administradores");
            return;
        }
        WorkspaceDataSource.Scope scope;
        try {
            scope = dataSource.enterDemo(control && !"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod()));
        } catch (SQLException | RuntimeException e) {
            LoggerFactory.getLogger(getClass()).warn("Could not initialize the isolated test workspace", e);
            response.sendError(503, "No se pudo abrir el área de prueba. Los datos reales no se modificaron.");
            return;
        }
        try (scope) {
            response.setHeader("Cache-Control", "no-store");
            chain.doFilter(request, response);
        }
    }
}
