package com.barstock.tenant;

import com.barstock.model.AppUser;
import com.barstock.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping("/api")
public class CompanyController {
    private final Companies companies;
    private final UserRepository users;
    private final com.barstock.demo.WorkspaceDataSource workspace;
    public CompanyController(Companies companies,UserRepository users,com.barstock.demo.WorkspaceDataSource workspace){this.companies=companies;this.users=users;this.workspace=workspace;}
    @GetMapping("/auth/config") public Map<String,Boolean> config(){return Map.of("multiTenant",companies.enabled());}
    @GetMapping("/master/companies") public List<Companies.Company> list(){return companies.list();}
    @PostMapping("/master/companies") public Companies.Company create(@Valid @RequestBody Companies.CompanyInput input,Principal p){return companies.create(input,p.getName());}
    public record Active(boolean active){}
    @PutMapping("/master/companies/{id}/active") public Companies.Company active(@PathVariable long id,@RequestBody Active input,Principal p){return companies.active(id,input.active(),p.getName());}
    @GetMapping("/admin/company") public Companies.Company company(){return companies.get(scope());}
    @PutMapping("/admin/company") public Companies.Company settings(@Valid @RequestBody Companies.Settings input,Principal p){return companies.settings(scope(),input,p.getName());}
    @PostMapping("/admin/users") public AppUser createUser(@Valid @RequestBody Companies.NewUser input,Principal p){return companies.provision(scope(),input,p.getName());}
    private long scope(){
        var scope=TenantContext.current();
        if(scope==null||workspace.isDemo())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return scope.companyId();
    }
}
