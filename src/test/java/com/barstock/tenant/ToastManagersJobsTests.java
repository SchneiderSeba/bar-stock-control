package com.barstock.tenant;

import com.barstock.managersnotes.toast.ManagersToastService;
import com.barstock.managersnotes.toast.ManagersToastService.DueReport;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** No real Toast requests. Latches hold deliberately slow or failed locations in known states. */
class ToastManagersJobsTests {
    private static final LocalDate DAY=LocalDate.of(2026,12,31);
    private final Companies companies=mock(Companies.class);
    private final ManagersToastService service=mock(ManagersToastService.class);
    private static DueReport report(long location){return new DueReport(location,DAY);}
    private static Companies.Company company(long id,boolean active){return new Companies.Company(id,"Synthetic "+id,active,"");}
    private static void waitFor(CountDownLatch latch)throws InterruptedException{
        assertTrue(latch.await(5,TimeUnit.SECONDS),"scheduled worker did not reach expected state");
    }
    private static long scopeId(){
        var scope=TenantContext.current();assertNotNull(scope);assertFalse(scope.master());
        assertEquals("system:toast-managers-sales",scope.actor());assertTrue(scope.reason().isEmpty());return scope.companyId();
    }

    @Test void slowCompanyCannotDelayOthersAndFailureDoesNotRetainAWorkerOrScope()throws Exception{
        when(companies.enabled()).thenReturn(true);
        when(companies.list()).thenReturn(List.of(company(3,true),company(1,true),company(2,true),company(4,false)));
        var snapshots=new ConcurrentHashMap<Long,List<DueReport>>();
        snapshots.put(1L,List.of(report(10),report(11)));snapshots.put(2L,List.of(report(20)));snapshots.put(3L,List.of(report(30)));
        when(service.dueReportsForTenant()).thenAnswer(call->snapshots.getOrDefault(scopeId(),List.of()));
        var started=new CountDownLatch(1);var release=new CountDownLatch(1);var fastDone=new CountDownLatch(2);var secondLocation=new CountDownLatch(1);
        var seen=new ConcurrentLinkedQueue<String>();var active=new AtomicInteger();var peak=new AtomicInteger();
        doAnswer(call->{
            long tenant=scopeId();long loc=((DueReport)call.getArgument(0)).locationId();
            seen.add(tenant+":"+loc);assertEquals(tenant,loc/10);int count=active.incrementAndGet();peak.accumulateAndGet(count,Math::max);
            try{
                if(loc==10){started.countDown();waitFor(release);}
                else waitFor(started);
                if(loc==20)throw new IllegalStateException("synthetic location failure");
                if(loc==11)secondLocation.countDown();
                return null;
            }finally{active.decrementAndGet();if(tenant!=1)fastDone.countDown();}
        }).when(service).runScheduledReport(any());
        var scheduler=new ToastManagersJobs(companies,service,true,false,2);
        try{
            scheduler.publishEligible();waitFor(started);waitFor(fastDone);
            // Tenant 2 failed, but tenant 3 used the released slot before the slow tenant finished.
            assertEquals(1,secondLocation.getCount());assertNull(TenantContext.current());
            snapshots.put(2L,List.of());snapshots.put(3L,List.of());
            scheduler.publishEligible(); // repeated discovery must not start another worker for location 10
            assertEquals(1,Collections.frequency(seen,"1:10"));
            release.countDown();waitFor(secondLocation);
            assertEquals(Set.of("1:10","1:11","2:20","3:30"),new HashSet<>(seen));
            assertEquals(4,seen.size());assertEquals(2,peak.get());
        }finally{release.countDown();scheduler.stop();}
    }

    @Test void rotationSurvivesFreshSnapshotsAndNeverQueuesMoreThanOneCopyOfActiveLocation()throws Exception{
        when(companies.enabled()).thenReturn(true);
        when(companies.list()).thenReturn(List.of(company(1,true),company(2,true)));
        when(service.dueReportsForTenant()).thenAnswer(call->scopeId()==1?List.of(report(10),report(11)):List.of(report(20)));
        var firstStarted=new CountDownLatch(1);var releaseFirst=new CountDownLatch(1);var otherStarted=new CountDownLatch(1);var releaseOther=new CountDownLatch(1);
        var thirdStarted=new CountDownLatch(1);var releaseThird=new CountDownLatch(1);var seen=new ConcurrentLinkedQueue<Long>();
        doAnswer(call->{
            long loc=((DueReport)call.getArgument(0)).locationId();assertEquals(loc/10,scopeId());seen.add(loc);
            if(loc==10){firstStarted.countDown();waitFor(releaseFirst);}
            if(loc==20){otherStarted.countDown();waitFor(releaseOther);}
            if(loc==11){thirdStarted.countDown();waitFor(releaseThird);}return null;
        }).when(service).runScheduledReport(any());
        var scheduler=new ToastManagersJobs(companies,service,true,false,1);
        try{
            scheduler.publishEligible();waitFor(firstStarted);
            for(int i=0;i<5;i++)scheduler.publishEligible(); // replace, do not append
            releaseFirst.countDown();waitFor(otherStarted);
            // Even if location 10 is still a due candidate, the other company gets the next slot.
            scheduler.publishEligible();releaseOther.countDown();waitFor(thirdStarted);
            assertEquals(List.of(10L,20L,11L),new ArrayList<>(seen));
        }finally{releaseFirst.countDown();releaseOther.countDown();scheduler.stop();releaseThird.countDown();}
    }

    @Test void legacyAllowsBoundedParallelLocationsAndDoNotCreateTenantScopes()throws Exception{
        when(service.dueReportsForTenant()).thenReturn(List.of(report(1),report(2),report(3)));
        var started=new CountDownLatch(2);var release=new CountDownLatch(1);var all=new CountDownLatch(3);
        var active=new AtomicInteger();var peak=new AtomicInteger();
        doAnswer(call->{
            assertNull(TenantContext.current());peak.accumulateAndGet(active.incrementAndGet(),Math::max);started.countDown();
            try{waitFor(release);return null;}finally{active.decrementAndGet();all.countDown();}
        }).when(service).runScheduledReport(any());
        var scheduler=new ToastManagersJobs(companies,service,true,false,2);
        try{
            scheduler.publishEligible();waitFor(started);assertEquals(2,active.get());release.countDown();waitFor(all);
            assertEquals(2,peak.get());verify(companies,never()).list();
        }finally{release.countDown();scheduler.stop();}
    }

    @Test void readySnapshotIsBoundedAndSubsequentPollsRotateThroughRemainingLocations()throws Exception{
        when(service.dueReportsForTenant()).thenReturn(java.util.stream.LongStream.rangeClosed(1,50).mapToObj(ToastManagersJobsTests::report).toList());
        var firstBatch=new CountDownLatch(16);var secondBatch=new CountDownLatch(16);var holdLast=new CountDownLatch(1);
        var seen=new ConcurrentLinkedQueue<Long>();
        doAnswer(call->{
            long loc=((DueReport)call.getArgument(0)).locationId();seen.add(loc);
            if(loc<=16)firstBatch.countDown();else secondBatch.countDown();
            if(loc==32)waitFor(holdLast);
            return null;
        }).when(service).runScheduledReport(any());
        var scheduler=new ToastManagersJobs(companies,service,true,false,1);
        try{
            scheduler.publishEligible();waitFor(firstBatch);
            assertEquals(java.util.stream.LongStream.rangeClosed(1,16).boxed().toList(),new ArrayList<>(seen));
            scheduler.publishEligible();waitFor(secondBatch);
            assertEquals(java.util.stream.LongStream.rangeClosed(1,32).boxed().toList(),new ArrayList<>(seen));
        }finally{holdLast.countDown();scheduler.stop();}
    }

    @Test void discoveryFailureAndDisabledCompaniesAreIsolated()throws Exception{
        when(companies.enabled()).thenReturn(true);
        when(companies.list()).thenReturn(List.of(company(1,false),company(2,true),company(3,true)));
        when(service.dueReportsForTenant()).thenAnswer(call->{
            if(scopeId()==2)throw new IllegalStateException("synthetic discovery failure");
            assertEquals(3L,scopeId());return List.of(report(30));
        });
        var done=new CountDownLatch(1);
        doAnswer(call->{assertEquals(3L,scopeId());done.countDown();return null;}).when(service).runScheduledReport(report(30));
        var scheduler=new ToastManagersJobs(companies,service,true,false,2);
        try{scheduler.publishEligible();waitFor(done);assertNull(TenantContext.current());verify(service,times(2)).dueReportsForTenant();}
        finally{scheduler.stop();}
    }

    @Test void shutdownInterruptsRunningWorkerAndDiscardsPendingJobs()throws Exception{
        when(service.dueReportsForTenant()).thenReturn(List.of(report(1),report(2)));
        var started=new CountDownLatch(1);var stopped=new CountDownLatch(1);var never=new CountDownLatch(1);
        doAnswer(call->{started.countDown();try{never.await();}catch(InterruptedException e){Thread.currentThread().interrupt();stopped.countDown();}return null;}).when(service).runScheduledReport(report(1));
        var scheduler=new ToastManagersJobs(companies,service,true,false,1);
        try{scheduler.publishEligible();waitFor(started);scheduler.stop();waitFor(stopped);scheduler.publishEligible();
            verify(service,never()).runScheduledReport(report(2));verify(service,times(1)).dueReportsForTenant();}
        finally{never.countDown();scheduler.stop();}
    }

    @Test void disabledMaintenanceAndInvalidWorkerCountsDoNotStartJobs(){
        try{
            var off=new ToastManagersJobs(companies,service,false,false,2);off.publishEligible();off.stop();
            var maintenance=new ToastManagersJobs(companies,service,true,true,2);maintenance.publishEligible();maintenance.stop();
            assertThrows(IllegalArgumentException.class,()->new ToastManagersJobs(companies,service,true,false,0));
            assertThrows(IllegalArgumentException.class,()->new ToastManagersJobs(companies,service,true,false,5));
            verifyNoInteractions(service);verify(companies,never()).list();
        }finally{assertNull(TenantContext.current());}
    }
}
