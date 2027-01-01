package com.barstock.tenant;

import com.barstock.managersnotes.toast.ManagersToastService;
import com.barstock.managersnotes.toast.ManagersToastService.DueReport;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Discover only active company scopes and dispatch a bounded number of independent reports. */
@Configuration
@EnableScheduling
class ToastManagersJobs {
    private static final Logger LOG=LoggerFactory.getLogger(ToastManagersJobs.class);
    private final Companies companies;
    private final ManagersToastService service;
    private final boolean enabled,maintenance,multi;
    private final int workers,companyLimit,pendingLimit;
    private final ExecutorService executor;
    private final AtomicBoolean scanning=new AtomicBoolean();
    private volatile boolean closed;

    // Only IDs/dates are buffered. The next tick replaces (never appends to) the waiting snapshot.
    // All dispatch state is guarded by this object's monitor; no DB or HTTP runs under that lock.
    private final NavigableMap<Long,NavigableMap<Long,DueReport>> pending=new TreeMap<>();
    private final Map<Long,Long> lastLocation=new HashMap<>();
    private final Map<Long,Integer> runningByCompany=new HashMap<>();
    private final Set<JobKey> running=new HashSet<>();
    private long lastCompany=Long.MIN_VALUE;
    private record JobKey(long companyId,long locationId) {}
    private record Job(long companyId,DueReport report) {
        JobKey key(){return new JobKey(companyId,report.locationId());}
    }

    ToastManagersJobs(Companies companies,ManagersToastService service,
                      @Value("${BARSTOCK_TOAST_JOBS_ENABLED:false}") boolean enabled,
                      @Value("${BARSTOCK_MAINTENANCE:false}") boolean maintenance,
                      @Value("${BARSTOCK_TOAST_JOB_WORKERS:2}") int workers){
        if(workers<1||workers>4)throw new IllegalArgumentException("BARSTOCK_TOAST_JOB_WORKERS must be between 1 and 4");
        this.companies=companies;this.service=service;this.enabled=enabled;this.maintenance=maintenance;
        this.workers=workers;this.multi=companies.enabled();
        // In multi-company mode a single company may not occupy every worker (unless serial mode was chosen).
        this.companyLimit=multi?Math.max(1,workers-1):workers;
        this.pendingLimit=workers*16; // bounded metadata backlog, at most 64 candidate reports
        AtomicInteger sequence=new AtomicInteger();
        this.executor=new ThreadPoolExecutor(workers,workers,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(workers),r->{
                // Do not inherit request authentication/demo or tenant thread-local state.
                Thread t=new Thread(null,r,"toast-report-"+sequence.incrementAndGet(),0,false);
                t.setDaemon(true);return t;
            });
    }

    @Scheduled(initialDelay=60_000,fixedDelay=60_000)
    public void publishEligible(){
        if(!enabled||maintenance||closed||!scanning.compareAndSet(false,true))return;
        try{
            Map<Long,List<DueReport>> snapshot=new TreeMap<>();
            if(!multi)snapshot.put(0L,discover(0L));
            else for(var company:companies.list())if(company.active())snapshot.put(company.id(),discover(company.id()));
            replacePending(snapshot);
        }catch(RuntimeException e){LOG.warn("Toast scheduling discovery failed; retrying on next tick.");}
        finally{scanning.set(false);}
    }

    private List<DueReport> discover(long companyId){
        try(var scope=scope(companyId)){return service.dueReportsForTenant();}
        catch(Exception e){LOG.warn("Toast report candidate discovery failed for one company; retrying on next tick.");return List.of();}
    }
    private AutoCloseable scope(long companyId){
        // The legacy deployment has no company/session scope. The multi-company path never uses master/demo.
        return multi?TenantContext.enter(new TenantContext.Scope(companyId,"system:toast-managers-sales","",false,"",0)):()->{};
    }

    private synchronized void replacePending(Map<Long,List<DueReport>> snapshot){
        if(closed)return;
        pending.clear();
        lastLocation.keySet().retainAll(snapshot.keySet());
        var remaining=new TreeMap<Long,NavigableMap<Long,DueReport>>();
        snapshot.forEach((companyId,reports)->{
            var byLocation=new TreeMap<Long,DueReport>();
            for(var report:reports)if(!running.contains(new JobKey(companyId,report.locationId())))
                byLocation.put(report.locationId(),report);
            if(!byLocation.isEmpty())remaining.put(companyId,byLocation);
        });
        // Bound the waiting metadata too, not just the executor. Fill this snapshot round-robin so one large
        // company cannot consume the entire backlog. Cursors advance on dispatch; omitted candidates return
        // in a later discovery, with those rotations avoiding repeatedly choosing the first IDs.
        long companyCursor=lastCompany;
        var locationCursor=new HashMap<>(lastLocation);
        for(int i=0;i<pendingLimit&&!remaining.isEmpty();i++){
            var tenantEntry=remaining.higherEntry(companyCursor);if(tenantEntry==null)tenantEntry=remaining.firstEntry();
            long companyId=tenantEntry.getKey();var locations=tenantEntry.getValue();
            var entry=locations.higherEntry(locationCursor.getOrDefault(companyId,Long.MIN_VALUE));if(entry==null)entry=locations.firstEntry();
            pending.computeIfAbsent(companyId,id->new TreeMap<>()).put(entry.getKey(),entry.getValue());
            companyCursor=companyId;locationCursor.put(companyId,entry.getKey());
            locations.remove(entry.getKey());if(locations.isEmpty())remaining.remove(companyId);
        }
        dispatch();
    }

    // Rotate by tenant and location IDs across ticks so a busy or repeatedly failing first location cannot
    // monopolize the front of the queue. A finishing worker refills a slot without waiting a whole minute.
    private Long nextCompany(){
        for(Long id:pending.tailMap(lastCompany,false).keySet())if(runningByCompany.getOrDefault(id,0)<companyLimit)return id;
        for(Long id:pending.headMap(lastCompany,true).keySet())if(runningByCompany.getOrDefault(id,0)<companyLimit)return id;
        return null;
    }
    private void dispatch(){
        while(!closed&&running.size()<workers){
            Long companyId=nextCompany();if(companyId==null)return;
            var byLocation=pending.get(companyId);
            var entry=byLocation.higherEntry(lastLocation.getOrDefault(companyId,Long.MIN_VALUE));
            if(entry==null)entry=byLocation.firstEntry();
            Job job=new Job(companyId,entry.getValue());
            byLocation.remove(entry.getKey());if(byLocation.isEmpty())pending.remove(companyId);
            lastLocation.put(companyId,entry.getKey());lastCompany=companyId;
            running.add(job.key());runningByCompany.merge(companyId,1,Integer::sum);
            try{executor.execute(()->run(job));}
            catch(RejectedExecutionException e){release(job);LOG.warn("Toast scheduler worker rejected; retrying on next tick.");return;}
        }
    }
    private void run(Job job){
        try{
            if(closed)return;
            try(var scope=scope(job.companyId())){service.runScheduledReport(job.report());}
        }catch(Exception e){LOG.warn("Toast scheduled report failed before completion; later jobs remain independent.");}
        finally{complete(job);}
    }
    private synchronized void complete(Job job){release(job);dispatch();}
    private void release(Job job){
        running.remove(job.key());runningByCompany.compute(job.companyId(),(id,n)->n==null||n<=1?null:n-1);
    }

    @PreDestroy void stop(){
        synchronized(this){closed=true;pending.clear();executor.shutdownNow();}
        // Interrupt bounded HTTP waits; a crashed or interrupted worker cannot publish after its durable lease expires.
        // Don't hold the dispatcher monitor while waiting for worker cleanup.
        try{if(!executor.awaitTermination(5,TimeUnit.SECONDS))LOG.warn("Toast scheduler workers still finishing during shutdown.");}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
