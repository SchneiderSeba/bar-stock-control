package com.barstock.tenant;

import com.barstock.managersnotes.toast.ManagersToastService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Establish only active company scopes; no privileged data source, master, or demo workspace. */
@Configuration
@EnableScheduling
class ToastManagersJobs {
    private final Companies companies;
    private final ManagersToastService service;
    private final boolean enabled;
    private final boolean maintenance;
    ToastManagersJobs(Companies companies,ManagersToastService service,
                      @Value("${BARSTOCK_TOAST_JOBS_ENABLED:false}") boolean enabled,
                      @Value("${BARSTOCK_MAINTENANCE:false}") boolean maintenance){
        this.companies=companies;this.service=service;this.enabled=enabled;this.maintenance=maintenance;
    }
    @Scheduled(initialDelay=60_000,fixedDelay=60_000)
    public void publishEligible(){
        if(!enabled||maintenance)return;
        if(!companies.enabled()){service.runDueForTenant();return;}
        for(var company:companies.list()){
            if(!company.active())continue;
            try(var scope=TenantContext.enter(new TenantContext.Scope(company.id(),"system:toast-managers-sales","",false,"",0))){
                service.runDueForTenant();
            }catch(Exception ignored){/* one company cannot stop the remaining scheduled reports */}
        }
    }
}
