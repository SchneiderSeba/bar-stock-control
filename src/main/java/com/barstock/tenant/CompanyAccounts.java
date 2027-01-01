package com.barstock.tenant;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.model.AppUser;
import com.barstock.repository.UserRepository;
import com.barstock.repository.TipEmployeeRepository;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Changes to the live identity directory must use the authorized company scope, not a client company ID. */
@Service
public class CompanyAccounts {
    private final Companies companies;
    private final WorkspaceDataSource workspace;
    private final JdbcTemplate db;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final TipEmployeeRepository employees;

    public CompanyAccounts(Companies companies,WorkspaceDataSource workspace,JdbcTemplate db,
                           UserRepository users,PasswordEncoder passwords,TipEmployeeRepository employees){
        this.companies=companies; this.workspace=workspace; this.db=db; this.users=users; this.passwords=passwords;this.employees=employees;
    }
    public record ActiveInput(@NotNull Boolean active,@NotBlank @Size(min=5,max=250) String reason){}
    public record RecoveryInput(@NotBlank @Size(min=12,max=72) String temporaryPassword,
                                @NotBlank @Size(min=5,max=250) String reason){}

    @Transactional
    public AppUser setActive(long id,ActiveInput input){
        var scope=lockCompanyAndActor();
        var user=target(scope,id);
        String reason=reason(input.reason());
        if(user.isActive()==input.active()) return user;
        if(input.active()){
            if(EmployeeAccounts.placeholder(user))throw new ResponseStatusException(HttpStatus.CONFLICT,"Configura primero las credenciales de este empleado");
            var employee=employees.findByUserId(user.getId());
            if(("EMPLOYEE".equals(user.getRole())&&employee.isEmpty())||employee.filter(e->!e.isActive()).isPresent())
                throw new ResponseStatusException(HttpStatus.CONFLICT,"La ficha vinculada debe estar activa");
        }
        if(!input.active()&&"COMPANY_ADMIN".equals(user.getRole())
                &&users.countByCompanyIdAndRoleAndActiveTrue(scope.companyId(),"COMPANY_ADMIN")<=1)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"La empresa debe conservar al menos un administrador activo");
        user.setActive(input.active());
        user.setSessionVersion(user.getSessionVersion()+1);
        companies.record(scope.actor(),scope.companyId(),input.active()?"ACTIVATE_USER":"DEACTIVATE_USER",auditReason(scope,id,reason));
        return users.saveAndFlush(user);
    }

    @Transactional
    public AppUser resetPassword(long id,RecoveryInput input){
        var scope=lockCompanyAndActor();
        var user=target(scope,id);
        String reason=reason(input.reason());
        if(input.temporaryPassword().getBytes(StandardCharsets.UTF_8).length>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"La contraseña no puede superar 72 bytes");
        if(EmployeeAccounts.placeholder(user))throw new ResponseStatusException(HttpStatus.CONFLICT,"Configura primero el usuario desde la ficha del empleado");
        if(passwords.matches(input.temporaryPassword(),user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Elige una contraseña distinta");
        user.setPasswordHash(passwords.encode(input.temporaryPassword()));
        user.setMustChangePassword(true);
        user.setSessionVersion(user.getSessionVersion()+1);
        companies.record(scope.actor(),scope.companyId(),"RESET_USER_PASSWORD",auditReason(scope,id,reason));
        return users.saveAndFlush(user);
    }

    TenantContext.Scope lockCompanyAndActor(){
        var scope=TenantContext.current();
        if(!companies.enabled()||scope==null||workspace.isDemo())throw forbidden();
        // Serialize account status decisions within each company (also with company suspension).
        boolean active=db.query("SELECT active FROM public.companies WHERE id=? FOR UPDATE",(rs,n)->rs.getBoolean(1),scope.companyId())
                .stream().findFirst().orElseThrow(CompanyAccounts::forbidden);
        // An old authenticated email can be recycled. Only the original immutable actor ID may authorize changes.
        if(scope.actorId()==null)throw forbidden();
        var actor=users.lockById(scope.actorId()).orElseThrow(CompanyAccounts::forbidden);
        if(!Objects.equals(actor.getEmail(),scope.actor())||!actor.isActive()||actor.getMustChangePassword()||actor.getSessionVersion()!=scope.sessionVersion()
                ||(scope.master()?!("MASTER".equals(actor.getRole())&&actor.getCompanyId()==null&&scope.reason()!=null&&scope.reason().trim().length()>=5)
                 :!active||!"COMPANY_ADMIN".equals(actor.getRole())||!Objects.equals(actor.getCompanyId(),scope.companyId())))
            throw forbidden();
        return scope;
    }

    private AppUser target(TenantContext.Scope scope,long id){
        var user=users.lockByIdAndCompany(id,scope.companyId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(!"USER".equals(user.getRole())&&!"COMPANY_ADMIN".equals(user.getRole())&&!"EMPLOYEE".equals(user.getRole()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(user.getEmail().equals(scope.actor()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Gestiona tu propia contraseña desde Mi cuenta");
        return user;
    }

    private static String reason(String text){
        String value=text==null?"":text.trim();
        if(value.length()<5||value.length()>250)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Indica un motivo de 5 a 250 caracteres");
        return value;
    }
    private static String auditReason(TenantContext.Scope scope,long id,String reason){
        return "Account ID "+id+" | "+reason+(scope.master()?" | Support: "+scope.reason():"");
    }
    private static ResponseStatusException forbidden(){return new ResponseStatusException(HttpStatus.FORBIDDEN);}
}
