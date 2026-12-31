package com.barstock.tenant;

import com.barstock.model.AppUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping("/api")
public class CompanyController {
    private final Companies companies;
    private final CompanyAccounts accounts;
    private final com.barstock.demo.WorkspaceDataSource workspace;
    public CompanyController(Companies companies,CompanyAccounts accounts,com.barstock.demo.WorkspaceDataSource workspace){this.companies=companies;this.accounts=accounts;this.workspace=workspace;}
    @GetMapping("/auth/config") public Map<String,Boolean> config(){return Map.of("multiTenant",companies.enabled());}
    @GetMapping("/master/companies") public List<Companies.Company> list(){return companies.list();}
    @PostMapping("/master/companies") public Companies.Company create(@Valid @RequestBody Companies.CompanyInput input,Principal p){return companies.create(input,p.getName());}
    public record Active(boolean active){}
    @PutMapping("/master/companies/{id}/active") public Companies.Company active(@PathVariable long id,@RequestBody Active input,Principal p){return companies.active(id,input.active(),p.getName());}
    @GetMapping("/admin/company") public Companies.Company company(){return companies.get(scope());}
    @PutMapping("/admin/company") public Companies.Company settings(@Valid @RequestBody Companies.Settings input,Principal p){return companies.settings(scope(),input,p.getName());}
    @PostMapping("/admin/users") public AppUser createUser(@Valid @RequestBody Companies.NewUser input,Principal p){return companies.provision(scope(),input,p.getName());}
    @PutMapping("/admin/users/{id}/active") public AppUser accountActive(@PathVariable long id,@Valid @RequestBody CompanyAccounts.ActiveInput input){return accounts.setActive(id,input);}
    @PostMapping("/admin/users/{id}/reset-password") public AppUser accountRecovery(@PathVariable long id,@Valid @RequestBody CompanyAccounts.RecoveryInput input){return accounts.resetPassword(id,input);}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    public ResponseEntity<?> invalid(){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("message","Revisa los datos de la cuenta."));}
    private long scope(){
        var scope=TenantContext.current();
        if(scope==null||workspace.isDemo())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return scope.companyId();
    }
}
