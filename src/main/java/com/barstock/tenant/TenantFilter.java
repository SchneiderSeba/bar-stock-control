package com.barstock.tenant;

import com.barstock.model.AppUser;
import com.barstock.repository.UserRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

/** Live identity is reread before routing; a client cannot supply an ordinary tenant. */
public final class TenantFilter extends OncePerRequestFilter {
    private final Companies companies;
    private final UserRepository users;
    public TenantFilter(Companies companies,UserRepository users){this.companies=companies;this.users=users;}
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        String path=req.getRequestURI().substring(req.getContextPath().length());
        if(!path.startsWith("/api/")){chain.doFilter(req,res);return;}
        if(!companies.enabled()){
            // Legacy/test employee identities still cannot bypass first login or a revoked session.
            var auth=SecurityContextHolder.getContext().getAuthentication();
            if(auth!=null&&auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_EMPLOYEE"))&&
                !path.equals("/api/auth/login")&&!path.equals("/api/auth/csrf")&&!path.equals("/api/auth/config")){
                var session=req.getSession(false);var user=users.findByEmail(auth.getName()).orElse(null);
                if(user==null||!user.isActive()||!"EMPLOYEE".equals(user.getRole())||session==null||
                  !user.getId().equals(session.getAttribute("barstock.auth.accountId"))||
                  !Long.valueOf(user.getSessionVersion()).equals(session.getAttribute("barstock.auth.sessionVersion"))){res.sendError(401);return;}
                if(user.getMustChangePassword()&&!path.equals("/api/auth/me")&&!path.equals("/api/auth/password")&&!path.equals("/api/auth/logout")){res.sendError(403);return;}
            }
            chain.doFilter(req,res);return;
        }
        res.setHeader("Cache-Control","private, no-store");
        if(path.equals("/api/health")||path.equals("/api/auth/login")||path.equals("/api/auth/config")||path.equals("/api/auth/csrf")||path.equals("/api/auth/register")){
            chain.doFilter(req,res);return;
        }
        var session=req.getSession(false);
        if(session==null||!Boolean.TRUE.equals(session.getAttribute("barstock.multitenant.authenticated"))){res.sendError(401,"Inicia sesión nuevamente");return;}
        var auth=SecurityContextHolder.getContext().getAuthentication();
        AppUser user=auth==null?null:users.findByEmail(auth.getName()).orElse(null);
        if(user==null||!user.isActive()||!user.getId().equals(session.getAttribute("barstock.auth.accountId"))||
                  !Long.valueOf(user.getSessionVersion()).equals(session.getAttribute("barstock.auth.sessionVersion"))||!auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_"+user.getRole()))){
            // A disabled, recovered, or password-rotated account cannot revive a previous cookie.
            try{session.invalidate();}catch(IllegalStateException ignored){}
            SecurityContextHolder.clearContext();
            res.sendError(401,"Inicia sesión nuevamente");return;
        }
        boolean master="MASTER".equals(user.getRole());
        if(user.getMustChangePassword()&&!path.equals("/api/auth/me")&&!path.equals("/api/auth/password")&&!path.equals("/api/auth/logout")){
            res.sendError(403,"Debes cambiar tu contraseña temporal");return;
        }
        if(path.startsWith("/api/auth/")){
            if(!master&&!path.equals("/api/auth/logout")&&(user.getCompanyId()==null||!companies.get(user.getCompanyId()).active())){res.sendError(401);return;}
            chain.doFilter(req,res);return;}
        // An old browser tab may hold forms from a different account after a new login
        // changes its session cookie. The asserted actor is only a freshness guard, not authorization.
        boolean asset=("GET".equals(req.getMethod())||"HEAD".equals(req.getMethod()))&&path.matches("/api/(products/[0-9]+/image|sales-reports/[0-9]+/file|purchase-orders/[a-f0-9-]+/documents/(pdf|csv))");
        String expectedActor=req.getHeader("X-BarStock-Actor");
        if(asset&&expectedActor==null)expectedActor=req.getParameter("barstockActor");
        if(!Long.toString(user.getId()).equals(expectedActor)){res.sendError(401,"La cuenta de esta pestaña cambió. Vuelve a iniciar sesión.");return;}
        if(path.startsWith("/api/master/")){
            if(!master){res.sendError(403);return;}
            chain.doFilter(req,res);return;
        }
        Long id=user.getCompanyId();
        String selected=req.getHeader("X-BarStock-Company");
        String reason=req.getHeader("X-BarStock-Support-Reason");
        // Direct browser downloads cannot set headers. A master asset must carry its explicit tenant.
        if(master){
            // A support selection belongs to this document, not a mutable shared session.
            if(asset && selected==null){selected=req.getParameter("barstockCompany");reason="Download/asset in support view";}
            try{id=Long.valueOf(selected);}catch(Exception e){res.sendError(403,"Selecciona una empresa");return;}
            if(id<=0||reason==null||reason.trim().length()<5||reason.length()>250){res.sendError(400,"Motivo de soporte requerido");return;}
        } else if(selected!=null||req.getParameter("barstockCompany")!=null){
            res.sendError(403);return;
        }
        if(id==null){res.sendError(403,"Cuenta sin empresa asignada");return;}
        Companies.Company company;
        try{company=companies.get(id);}catch(org.springframework.web.server.ResponseStatusException e){res.sendError(403);return;}
        if(!company.active()&&!master){res.sendError(403,"Empresa suspendida");return;}
        // Master support must not trigger irreversible external supplier contact.
        if(master&&path.matches("/api/purchase-orders/[^/]+/send")){res.sendError(403);return;}
        if(master)companies.record(user.getEmail(),id,"SUPPORT "+req.getMethod(),reason);
        try(var scope=TenantContext.enter(new TenantContext.Scope(id,user.getEmail(),master?reason:"",master,company.replyTo(),user.getSessionVersion(),user.getId()))){
            chain.doFilter(req,res);
        }catch(IOException|ServletException e){throw e;}catch(Exception e){throw new ServletException(e);}
    }
}
