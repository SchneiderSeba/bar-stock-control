package com.barstock.tenant;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.model.*;
import com.barstock.repository.*;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.dao.DataIntegrityViolationException;
import java.security.SecureRandom;
import com.barstock.orders.OrderMail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A workforce record is scoped separately from authentication. Only explicit administration grants access. */
@Service
public class EmployeeAccounts {
    private final Companies companies;
    private final CompanyAccounts lifecycle;
    private final WorkspaceDataSource workspace;
    private final TipEmployeeRepository employees;
    private final UserRepository users;
    private final BarLocationRepository locations;
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final SecureRandom random=new SecureRandom();
    public EmployeeAccounts(Companies companies, CompanyAccounts lifecycle, WorkspaceDataSource workspace,
                            TipEmployeeRepository employees, UserRepository users, BarLocationRepository locations,
                            JdbcTemplate db, PasswordEncoder passwords){
        this.companies=companies;this.lifecycle=lifecycle;this.workspace=workspace;this.employees=employees;
        this.users=users;this.locations=locations;this.db=db;this.passwords=passwords;
    }
    public record AccountView(Long id,String login,String role,boolean active,boolean mustChangePassword,boolean placeholder,boolean managementEligible){}
    public record EmailUpdate(AccountView account,String contactEmail,
                              @JsonInclude(JsonInclude.Include.NON_NULL) TemporaryCredentials temporaryCredentials){}
    public record ProfileView(Long id,String name,String position,TipEmployee.Sector sector,TipEmployee.Team team,String location){}
    /** Returned only by the committed create operation, never persisted or included in account reads. */
    public record TemporaryCredentials(Long accountId,String login,String role,boolean active,String temporaryPassword){
        @Override public String toString(){return "[one-time employee credentials]";}
    }

    /** Serialize all identity/profile transitions in a company, before acquiring any employee/account lock. */
    public void lockCompany(){
        var scope=TenantContext.current();
        if(companies.enabled()&&scope!=null&&!workspace.isDemo())
            db.query("SELECT id FROM public.companies WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),scope.companyId());
    }
    public void validateLocation(Long id){
        if(id!=null&&locations.findById(id).isEmpty())throw bad("Localización no disponible.");
    }
    /** New operational records always start with inactive, unguessable credentials and a restricted role. */
    public Long provisionPlaceholder(String name){
        AppUser u=new AppUser();u.setName(name.substring(0,Math.min(120,name.length())));
        u.setEmail("employee-"+UUID.randomUUID().toString().replace("-",""));
        u.setPasswordHash("{unusable}"+UUID.randomUUID());u.setRole("EMPLOYEE");u.setActive(false);u.setMustChangePassword(true);
        var scope=TenantContext.current();if(scope!=null)u.setCompanyId(scope.companyId());
        return users.saveAndFlush(u).getId();
    }
    public boolean emailProvisioningEnabled(){return companies.enabled();}
    /** This must run inside the same transaction as the employee insert. Only a live company admin can issue credentials. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public TemporaryCredentials provisionEmail(String name,String rawEmail,TipEmployee.Sector sector,boolean active){
        var scope=requireEmailAdmin();
        String login=normalizedLogin(rawEmail);
        // The global identity key is unique; never disclose the owner of a conflicting identity or reset it.
        if(users.existsByEmailIgnoreCase(login))throw emailConflict();
        String temporary=temporaryPassword();
        AppUser u=new AppUser();u.setName(name.substring(0,Math.min(120,name.length())));u.setEmail(login);
        u.setCompanyId(scope.companyId());u.setRole(sector==TipEmployee.Sector.MANAGERS?"COMPANY_ADMIN":"EMPLOYEE");
        u.setPasswordHash(passwords.encode(temporary));u.setMustChangePassword(true);u.setActive(active);
        saveEmailIdentity(u);
        audit(scope,u,"PROVISION_EMPLOYEE_EMAIL","Employee account provisioned with temporary credential");
        return new TemporaryCredentials(u.getId(),u.getEmail(),u.getRole(),u.isActive(),temporary);
    }
    private TenantContext.Scope requireEmailAdmin(){
        var scope=TenantContext.current();
        if(scope==null||scope.master()||workspace.isDemo()||!companies.enabled())throw forbidden();
        // Revalidate the live actor and lock the company before touching employee/account rows.
        return requireAdmin();
    }
    private static String normalizedLogin(String rawEmail){
        String login=rawEmail==null?"":rawEmail.strip().toLowerCase(Locale.ROOT);
        if(!OrderMail.validEmail(login)||login.codePoints().anyMatch(Character::isWhitespace))throw bad("Introduce un email válido para el acceso.");
        return login;
    }
    private String temporaryPassword(){
        byte[] entropy=new byte[24];random.nextBytes(entropy);
        String temporary=Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        Arrays.fill(entropy,(byte)0);
        return temporary;
    }
    private void saveEmailIdentity(AppUser user){
        // The global unique index is the last line of defense across concurrent companies.
        try{users.saveAndFlush(user);}catch(DataIntegrityViolationException ex){throw emailConflict();}
    }
    private static String contact(String value){return value==null?"":value;}
    /** Email changes are deliberate identity operations, never an implicit effect of a profile edit. */
    @Transactional
    public EmailUpdate changeEmail(long id,long expectedAccount,String expectedLogin,String expectedContact,
                                  boolean expectedPlaceholder,boolean expectedManagement,boolean expectedEmployeeActive,
                                  String email,Boolean activate,String why){
        var scope=requireEmailAdmin();
        TipEmployee e=employee(id,true);AppUser u=linked(e,true);
        if(u.getId()!=expectedAccount||!Objects.equals(u.getEmail(),expectedLogin)
                ||!contact(e.getEmail()).equals(contact(expectedContact))
                ||placeholder(u)!=expectedPlaceholder||eligible(e)!=expectedManagement||e.isActive()!=expectedEmployeeActive)
            throw conflict("La ficha o cuenta cambió. Vuelve a abrirla y confirma de nuevo.");
        if(u.getEmail().equals(scope.actor()))throw conflict("No puedes cambiar tu propio email de acceso desde esta ficha.");
        if(!Set.of("EMPLOYEE","COMPANY_ADMIN").contains(u.getRole())||("COMPANY_ADMIN".equals(u.getRole())&&!eligible(e)))
            throw conflict("Revisa la vinculación y el rol de la cuenta.");
        String login=normalizedLogin(email),note=reason(why);
        boolean pending=placeholder(u);
        if((pending&&activate==null)||(!pending&&activate!=null))throw bad("Confirma el estado inicial solo al configurar una cuenta pendiente.");
        if(pending&&Boolean.TRUE.equals(activate)&&!e.isActive())throw conflict("Activa primero la ficha del empleado.");
        if(!login.equals(u.getEmail())&&users.existsByEmailIgnoreCaseAndIdNot(login,u.getId()))throw emailConflict();
        if(!pending&&login.equals(u.getEmail())&&login.equals(e.getEmail()))return new EmailUpdate(view(e,u),login,null);
        TemporaryCredentials credentials=null;
        if(pending){
            // Preserve the account ID and create a fresh, one-time credential just as at initial creation.
            String temporary=temporaryPassword();
            u.setRole(eligible(e)?"COMPANY_ADMIN":"EMPLOYEE");u.setPasswordHash(passwords.encode(temporary));
            u.setMustChangePassword(true);u.setActive(Boolean.TRUE.equals(activate));
            credentials=new TemporaryCredentials(u.getId(),login,u.getRole(),u.isActive(),temporary);
        }
        // Existing credentials, privileges, and enabled status are preserved. Revoke sessions only when identity changes.
        boolean identityChanged=pending||!login.equals(u.getEmail());
        u.setEmail(login);e.setEmail(login);
        if(identityChanged){u.setSessionVersion(u.getSessionVersion()+1);saveEmailIdentity(u);}
        employees.saveAndFlush(e);
        audit(scope,u,pending?"PROVISION_EXISTING_EMPLOYEE_EMAIL":identityChanged?"CHANGE_EMPLOYEE_LOGIN":"SYNC_EMPLOYEE_CONTACT",note);
        return new EmailUpdate(view(e,u),login,credentials);
    }
    private static ResponseStatusException emailConflict(){return conflict("Email no disponible. Revisa las cuentas y fichas existentes; no se modificó ninguna contraseña.");}
    public static boolean placeholder(AppUser u){return !u.isActive()&&u.getPasswordHash().startsWith("{unusable}");}
    private static boolean eligible(TipEmployee e){return e.getSector()==TipEmployee.Sector.MANAGERS;}
    private static boolean management(TipEmployee.Sector sector){return sector==TipEmployee.Sector.MANAGERS;}
    private AppUser linked(TipEmployee e,boolean lock){
        if(e.getUserId()==null)throw conflict("El empleado todavía no tiene una cuenta vinculada.");
        var scope=TenantContext.current();
        var result=lock?(scope==null?users.lockById(e.getUserId()):users.lockByIdAndCompany(e.getUserId(),scope.companyId())):users.findById(e.getUserId());
        AppUser u=result.orElseThrow(EmployeeAccounts::missing);
        if(scope!=null&&!Objects.equals(u.getCompanyId(),scope.companyId()))throw missing();
        return u;
    }
    private TipEmployee employee(long id,boolean lock){return (lock?employees.findLockedById(id):employees.findById(id)).orElseThrow(EmployeeAccounts::missing);}
    private AccountView view(TipEmployee e,AppUser u){return new AccountView(u.getId(),u.getEmail(),u.getRole(),u.isActive(),u.getMustChangePassword(),placeholder(u),eligible(e));}
    private String actor(){return SecurityContextHolder.getContext().getAuthentication()==null?"":SecurityContextHolder.getContext().getAuthentication().getName();}
    private TenantContext.Scope requireAdmin(){return lifecycle.lockCompanyAndActor();}
    private void audit(TenantContext.Scope scope,AppUser u,String action,String reason){companies.record(scope.actor(),scope.companyId(),action,"Account ID "+u.getId()+" | "+reason);}
    private static String reason(String text){if(text==null||text.strip().length()<5||text.strip().length()>250)throw bad("Indica un motivo de 5 a 250 caracteres.");return text.strip();}
    private static void freshPassword(String password){if(password==null||password.length()<12||password.getBytes(StandardCharsets.UTF_8).length>72)throw bad("La contraseña temporal debe tener al menos 12 caracteres y máximo 72 bytes.");}
    private void retainAdmin(TenantContext.Scope scope,AppUser u){
        if(u.getEmail().equals(scope.actor()))throw conflict("No puedes retirar tu propio acceso de administración.");
        if(u.isActive()&&"COMPANY_ADMIN".equals(u.getRole())&&users.countByCompanyIdAndRoleAndActiveTrue(scope.companyId(),"COMPANY_ADMIN")<=1)
            throw conflict("Debe quedar al menos un administrador activo.");
    }
    /** Profile edits cannot retain admin access across a department change, remove the last administrator,
     * or revive an account simply by marking the employee active again. */
    public void beforeUpdate(TipEmployee e,TipEmployee.Team team,TipEmployee.Sector sector,boolean active){
        if(e.getUserId()==null)return;
        AppUser u=linked(e,true);
        if("COMPANY_ADMIN".equals(u.getRole())&&!management(sector))throw conflict("Retira primero el rol administrador de esta cuenta.");
        if(e.isActive()&&!active&&u.isActive()){
            if(companies.enabled()&&!workspace.isDemo()){
                var scope=requireAdmin();retainAdmin(scope,u);audit(scope,u,"DEACTIVATE_EMPLOYEE_ACCOUNT","Employee profile deactivated");
            }
            u.setActive(false);u.setSessionVersion(u.getSessionVersion()+1);users.saveAndFlush(u);
        }
    }
    @Transactional(readOnly=true)
    public AccountView get(long id){
        var scope=TenantContext.current();var auth=SecurityContextHolder.getContext().getAuthentication();
        if(scope==null||workspace.isDemo()||auth==null||auth.getAuthorities().stream().noneMatch(a->Set.of("ROLE_COMPANY_ADMIN","ROLE_MASTER").contains(a.getAuthority())))throw forbidden();
        TipEmployee e=employee(id,false);return view(e,linked(e,false));
    }
    @Transactional
    public AccountView setup(long id,long expectedAccount,String username,String password,boolean activate,String why){
        var scope=requireAdmin();TipEmployee e=employee(id,true);AppUser u=linked(e,true);
        if(!u.getId().equals(expectedAccount)||!placeholder(u))throw conflict("La cuenta ya fue configurada. Usa el restablecimiento de contraseña.");
        if(username==null||!username.strip().toLowerCase(Locale.ROOT).matches("[a-z][a-z0-9._-]{2,79}"))throw bad("Usuario: 3–80 caracteres, comienza con letra, sin espacios ni @.");
        String login=username.strip().toLowerCase(Locale.ROOT);freshPassword(password);String note=reason(why);
        if(activate&&!e.isActive())throw conflict("Activa primero la ficha del empleado.");
        if(users.findByEmail(login).filter(a->!a.getId().equals(u.getId())).isPresent())throw conflict("Usuario no disponible.");
        u.setEmail(login);u.setPasswordHash(passwords.encode(password));u.setMustChangePassword(true);u.setActive(activate);
        u.setSessionVersion(u.getSessionVersion()+1);users.saveAndFlush(u);audit(scope,u,"SETUP_EMPLOYEE_LOGIN",note);return view(e,u);
    }
    @Transactional
    public AccountView link(long id,long expectedAccount,long candidateId,String why){
        var scope=requireAdmin();TipEmployee e=employee(id,true);AppUser old=linked(e,true);
        if(old.getId()!=expectedAccount||!placeholder(old))throw conflict("Solo se reemplaza una cuenta pendiente que nunca ha sido activada.");
        if(old.getId()==candidateId)throw bad("Selecciona otra cuenta.");
        AppUser candidate=users.lockByIdAndCompany(candidateId,scope.companyId()).orElseThrow(EmployeeAccounts::missing);
        if(!Set.of("USER","EMPLOYEE","COMPANY_ADMIN").contains(candidate.getRole())||employees.findByUserId(candidateId).isPresent())throw conflict("Cuenta no disponible para vincular.");
        if("COMPANY_ADMIN".equals(candidate.getRole())&&!eligible(e))throw bad("Solo Management puede vincular una cuenta administradora.");
        if(!e.isActive()&&candidate.isActive())throw conflict("Una cuenta activa requiere una ficha activa.");
        String note=reason(why);
        if("USER".equals(candidate.getRole())){candidate.setRole("EMPLOYEE");candidate.setSessionVersion(candidate.getSessionVersion()+1);users.saveAndFlush(candidate);}
        e.setUserId(candidate.getId());employees.saveAndFlush(e);
        // The disabled unused identity is retained; no historical credentials or accounts are deleted.
        audit(scope,candidate,"LINK_EMPLOYEE_ACCOUNT",note);return view(e,candidate);
    }
    @Transactional
    public AccountView role(long id,long expectedAccount,String target,String why){
        var scope=requireAdmin();TipEmployee e=employee(id,true);AppUser u=linked(e,true);
        if(u.getId()!=expectedAccount||!Set.of("EMPLOYEE","COMPANY_ADMIN").contains(target))throw bad("Rol o cuenta no válidos.");
        if(!Set.of("EMPLOYEE","COMPANY_ADMIN").contains(u.getRole()))throw conflict("Revisa la vinculación de la cuenta.");
        if("COMPANY_ADMIN".equals(target)&&(!eligible(e)||!e.isActive()))throw bad("Solo un empleado activo de Management puede ser administrador.");
        if(target.equals(u.getRole()))return view(e,u);
        if("EMPLOYEE".equals(target))retainAdmin(scope,u);
        String note=reason(why);u.setRole(target);u.setSessionVersion(u.getSessionVersion()+1);users.saveAndFlush(u);audit(scope,u,"CHANGE_EMPLOYEE_ROLE",note);return view(e,u);
    }
    /** No payroll/stock data, colleagues, contacts or admin fields are returned. */
    @Transactional(readOnly=true)
    public ProfileView self(){
        var scope=TenantContext.current();
        var u=(companies.enabled()&&scope!=null&&scope.actorId()!=null?users.findById(scope.actorId()):users.findByEmail(actor()))
                .orElseThrow(EmployeeAccounts::missing);
        if(companies.enabled()&&(scope==null||!Objects.equals(scope.actor(),u.getEmail())||scope.sessionVersion()!=u.getSessionVersion()))throw forbidden();
        if(!"EMPLOYEE".equals(u.getRole())||!u.isActive()||u.getMustChangePassword()||workspace.isDemo()||
            (companies.enabled()&&(scope==null||!Objects.equals(u.getCompanyId(),scope.companyId()))))throw forbidden();
        var e=employees.findByUserId(u.getId()).filter(TipEmployee::isActive).orElseThrow(EmployeeAccounts::missing);
        String loc=e.getHomeLocationId()==null?null:locations.findById(e.getHomeLocationId()).map(BarLocation::getName).orElse(null);
        return new ProfileView(e.getId(),e.getName(),e.getPosition(),e.getSector(),e.getTeam(),loc);
    }
    private static ResponseStatusException bad(String reason){return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);}
    private static ResponseStatusException conflict(String reason){return new ResponseStatusException(HttpStatus.CONFLICT,reason);}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Empleado o cuenta no disponible.");}
    private static ResponseStatusException forbidden(){return new ResponseStatusException(HttpStatus.FORBIDDEN);}
}
