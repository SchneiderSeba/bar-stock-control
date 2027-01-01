package com.barstock.managersnotes.toast;

import com.barstock.service.BusinessCalendar;
import com.barstock.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.barstock.managersnotes.toast.ToastSalesCalculatorTests.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Optional real-RLS scheduler test; runs only against an explicitly supplied disposable local PostgreSQL database. */
@EnabledIfEnvironmentVariable(named="BARSTOCK_TOAST_SCHEDULER_TEST_JDBC_URL",matches="jdbc:postgresql://(localhost|127\\.0\\.0\\.1)(:[0-9]+)?/.*")
@SpringBootTest(properties={"barstock.multitenant=true","BARSTOCK_TOAST_JOBS_ENABLED=true","BARSTOCK_TOAST_JOB_WORKERS=2",
    "BARSTOCK_TOAST_SECRET_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@DirtiesContext
class ToastScheduledTenantPostgresTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BARSTOCK_TOAST_SCHEDULER_TEST_JDBC_URL"));
        r.add("spring.datasource.username",()->System.getenv("BARSTOCK_TOAST_SCHEDULER_TEST_PGUSER"));
        r.add("spring.datasource.password",()->System.getenv("BARSTOCK_TOAST_SCHEDULER_TEST_PGPASSWORD"));
    }
    @Autowired JdbcTemplate db;
    @Autowired ManagersToastService service;
    @Autowired ToastSecretBox secrets;
    @Autowired ApplicationContext context;
    @MockitoBean ToastSourceFactory source;
    @MockitoSpyBean BusinessCalendar calendar;

    private record Venue(long company,long location,String restaurant,String clientId){}
    // Enter the same package-private scope boundary as the scheduler for test fixture setup/readback.
    private AutoCloseable scope(long company){
        return ReflectionTestUtils.invokeMethod(TenantContext.class,"enter",new TenantContext.Scope(company,"synthetic-test","",false,"",0));
    }
    private Venue venue(boolean active)throws Exception{
        String name=UUID.randomUUID().toString();
        long company=db.queryForObject("INSERT INTO public.companies(name,reply_to,active) VALUES(?,?,?) RETURNING id",Long.class,"Synthetic scheduler "+name,"",active);
        try(var ignored=scope(company)){
            long location=db.queryForObject("INSERT INTO bar_locations(name,address) VALUES('Synthetic','Fixture') RETURNING id",Long.class);
            String restaurant=id(name),client="fixture-"+name;
            String cipher=secrets.encrypt(new ToastSecretBox.Credentials(client,"synthetic-secret"),company,location,restaurant);
            db.update("INSERT INTO manager_toast_configs(location_id,restaurant_guid,credential_cipher,auto_enabled,first_day,revision) VALUES(?,?,?,true,?,1)",location,restaurant,cipher,DAY);
            return new Venue(company,location,restaurant,client);
        }
    }
    private boolean finalReport(Venue v,double expected){
        try(var ignored=scope(v.company())){
            var sales=service.get(v.location(),DAY);
            return "FINAL".equals(sales.state())&&sales.todayTotal().doubleValue()==expected;
        }catch(Exception e){throw new AssertionError(e);}
    }
    private static void await(BooleanSupplier done)throws InterruptedException{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(!done.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(25);
        assertTrue(done.getAsBoolean(),"expected scoped report to finish");
    }
    @Test void actualScopedWorkersPublishToTheirOwnTenantAndStaleOrAcrossTenantCandidateCannotRead()throws Exception{
        doReturn(Instant.parse("2026-12-31T00:01:00Z")).when(calendar).now();
        Venue slow=venue(true),fast=venue(true),disabled=venue(false);
        var slowStarted=new CountDownLatch(1);var release=new CountDownLatch(1);
        var slowFixture=new Fixture();slowFixture.day(DAY,"slow",check("same-check","17.25",FOOD,true));slowFixture.history(DAY);
        var fastFixture=new Fixture();fastFixture.day(DAY,"fast",check("same-check","42.60",FOOD,true));fastFixture.history(DAY);
        when(source.open(anyString(),any())).thenAnswer(call->{
            String restaurant=call.getArgument(0);var credentials=(ToastSecretBox.Credentials)call.getArgument(1);
            assertNotNull(TenantContext.current());assertFalse(TenantContext.current().master());
            if(restaurant.equals(slow.restaurant())){
                assertEquals(slow.company(),TenantContext.current().companyId());assertEquals(slow.clientId(),credentials.clientId());
                slowStarted.countDown();assertTrue(release.await(15,TimeUnit.SECONDS));return slowFixture;
            }
            assertEquals(fast.restaurant(),restaurant);assertEquals(fast.company(),TenantContext.current().companyId());assertEquals(fast.clientId(),credentials.clientId());
            return fastFixture;
        });
        var scheduler=context.getBean("toastManagersJobs");
        try{
            // No-scope restricted DB sees no Toast configs; each discovery sees only its company.
            assertTrue(service.dueReportsForTenant().isEmpty());
            try(var ignored=scope(fast.company())){
                assertEquals(java.util.List.of(new ManagersToastService.DueReport(fast.location(),DAY)),service.dueReportsForTenant());
                assertThrows(ResponseStatusException.class,()->service.runScheduledReport(new ManagersToastService.DueReport(slow.location(),DAY)));
            }
            ReflectionTestUtils.invokeMethod(scheduler,"publishEligible");
            assertTrue(slowStarted.await(10,TimeUnit.SECONDS));
            await(()->finalReport(fast,42.60)); // slow tenant still blocked in network phase
            assertFalse(finalReport(slow,17.25));
            ReflectionTestUtils.invokeMethod(scheduler,"publishEligible"); // in-flight lease/snapshot dedup
            release.countDown();await(()->finalReport(slow,17.25));
            try(var ignored=scope(disabled.company())){assertEquals("UNAVAILABLE",service.get(disabled.location(),DAY).state());}
            assertTrue(service.dueReportsForTenant().isEmpty());assertNull(TenantContext.current());
            verify(source,times(2)).open(anyString(),any());
        }finally{release.countDown();}
    }
}
