package com.barstock.tenant;

import com.barstock.model.AppUser;
import com.barstock.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class Companies {
    private final JdbcTemplate db;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final boolean enabled;
    public Companies(JdbcTemplate db, UserRepository users, PasswordEncoder passwords,
                     @Value("${barstock.multitenant:false}") boolean enabled) {
        this.db=db; this.users=users; this.passwords=passwords; this.enabled=enabled;
    }
    public boolean enabled(){return enabled;}
    public record Company(long id,String name,boolean active,String replyTo){}
    public record CompanyInput(@NotBlank @Size(max=120) String name,@Email @Size(max=180) String replyTo,
                               @NotNull @Valid NewUser admin){}
    public record NewUser(@NotBlank @Size(max=120) String name,@Email @NotBlank @Size(max=180) String email,
                          @NotBlank @Size(min=12,max=72) String password, @NotBlank String role){}
    public record Settings(@NotBlank @Size(max=120) String name, @Email @Size(max=180) String replyTo){}
    public Company get(long id) {
        requireEnabled();
        return db.query("SELECT id,name,active,reply_to FROM public.companies WHERE id=?", (r,n)->new Company(r.getLong(1),r.getString(2),r.getBoolean(3),r.getString(4)),id)
                .stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public List<Company> list() {
        requireEnabled();
        return db.query("SELECT id,name,active,reply_to FROM public.companies ORDER BY name,id",(r,n)->new Company(r.getLong(1),r.getString(2),r.getBoolean(3),r.getString(4)));
    }
    @Transactional public Company create(CompanyInput input,String actor) {
        requireEnabled();
        Long id=db.queryForObject("INSERT INTO public.companies(name,reply_to) VALUES (?,?) RETURNING id",Long.class,input.name().trim(),email(input.replyTo()));
        createUser(id,input.admin(),"COMPANY_ADMIN");
        record(actor,id,"CREATE_COMPANY", "Initial administrator provisioned");
        return get(id);
    }
    @Transactional public Company settings(long id,Settings input,String actor) {
        requireEnabled();
        db.update("UPDATE public.companies SET name=?,reply_to=? WHERE id=?",input.name().trim(),email(input.replyTo()),id);
        record(actor,id,"UPDATE_SETTINGS","Company contact settings changed");
        return get(id);
    }
    @Transactional public Company active(long id,boolean active,String actor) {
        requireEnabled();
        if(db.update("UPDATE public.companies SET active=? WHERE id=?",active,id)!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        record(actor,id,active?"ACTIVATE_COMPANY":"SUSPEND_COMPANY","Status changed");
        return get(id);
    }
    @Transactional public AppUser provision(long id,NewUser input,String actor) {
        if(!get(id).active())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!Set.of("USER","COMPANY_ADMIN").contains(input.role()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Rol no permitido");
        AppUser user=createUser(id,input,input.role());
        record(actor,id,"PROVISION_USER","Account ID "+user.getId());
        return user;
    }
    private AppUser createUser(long id,NewUser input,String role) {
        if(input.password().getBytes(StandardCharsets.UTF_8).length>72)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Contraseña de más de 72 bytes");
        String email=email(input.email());
        if(users.findByEmail(email).isPresent())throw new ResponseStatusException(HttpStatus.CONFLICT,"Email no disponible");
        AppUser user=new AppUser();user.setEmail(email);user.setName(input.name().trim());user.setRole(role);
        user.setCompanyId(id);user.setPasswordHash(passwords.encode(input.password()));user.setMustChangePassword(true);
        return users.saveAndFlush(user);
    }
    public void record(String actor,long id,String action,String reason) {
        db.update("INSERT INTO public.company_audit(company_id,actor,action,reason) VALUES (?,?,?,?)",id,actor,action,reason);
    }
    private static String email(String value){return value==null?"":value.trim().toLowerCase(Locale.ROOT);}
    private void requireEnabled(){if(!enabled)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
}
