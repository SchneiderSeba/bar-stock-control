package com.barstock.managersnotes.toast;

import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.time.*;
import java.util.*;

import static com.barstock.managersnotes.toast.ToastSalesCalculatorTests.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"BARSTOCK_TOAST_SECRET_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=","BARSTOCK_TOAST_JOBS_ENABLED=false"})
@AutoConfigureMockMvc @WithMockUser(username="toast-test@example.invalid",roles="ADMIN")
class ManagersToastIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired com.barstock.demo.WorkspaceDataSource workspace;
    @Autowired ToastSecretBox secrets;
    @MockitoBean ToastSourceFactory source;
    @MockitoSpyBean BusinessCalendar calendar;
    private static final String GENERAL="/api/general/managers-notes/toast/", ADMIN="/api/admin/managers-notes/toast/";
    private long location()throws Exception{
        return json.readTree(mvc.perform(post("/api/locations").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Toast test venue\",\"address\":\"Synthetic Dublin\"}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    private void time(String t){doReturn(Instant.parse(t)).when(calendar).now();}
    private String connection(String venue,LocalDate first,long revision,boolean includeSecret){
        var body=json.createObjectNode().put("restaurantGuid",id(venue)).put("autoEnabled",false).put("firstDay",first.toString()).put("revision",revision);
        if(includeSecret)body.put("clientId","synthetic-test-id").put("clientSecret","synthetic-test-secret");
        return body.toString();
    }
    private JsonNode refresh(long l,LocalDate d)throws Exception{
        return json.readTree(mvc.perform(post(GENERAL+l+"/refresh").param("date",d.toString()).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test void manualAnytimeProvisionalAtomicFinalAndImmutableCarryWithFailure()throws Exception{
        long loc;
        try{
            time("2026-12-30T12:00:00Z");loc=location();var f=new Fixture();
            when(source.open(anyString(),any())).thenReturn(f);
            f.day(DAY,"day",check("l-pending","13.57",BEER,false),check("l-c","20.00",FOOD,true));f.history(DAY);
            mvc.perform(get(GENERAL+loc+"/sales").param("date",DAY.toString())).andExpect(jsonPath("$.state").value("UNAVAILABLE")).andExpect(jsonPath("$.todayFood").doesNotExist());
            mvc.perform(put(ADMIN+loc).with(csrf()).with(user("ordinary").roles("USER")).contentType(MediaType.APPLICATION_JSON)
                .content(connection("loc",DAY,0,true))).andExpect(status().isForbidden());
            mvc.perform(put(ADMIN+loc).with(csrf()).with(user("master").roles("MASTER")).contentType(MediaType.APPLICATION_JSON)
                .content(connection("loc",DAY,0,true))).andExpect(status().isForbidden());
            var config=mvc.perform(put(ADMIN+loc).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("loc",DAY,0,true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(true)).andReturn().getResponse().getContentAsString();
            assertFalse(config.contains("synthetic-test-secret"));assertFalse(config.contains("credentialCipher"));
            assertFalse(db.queryForObject("SELECT credential_cipher FROM manager_toast_configs WHERE location_id=?",String.class,loc).contains("synthetic-test-secret"));
            verify(source,never()).open(anyString(),any());
            var provisional=refresh(loc,DAY);assertEquals("PROVISIONAL",provisional.path("state").asText());assertEquals(20,provisional.path("todayTotal").asDouble());
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM manager_toast_receipts WHERE location_id=?",Integer.class,loc));
            time("2026-12-31T00:00:01Z");
            var first=refresh(loc,DAY);assertEquals("FINAL",first.path("state").asText());assertEquals(1,first.path("pendingChecks").asInt());
            assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM manager_toast_receipts WHERE location_id=?",Integer.class,loc));
            var later=DAY.plusDays(1);
            f.day(later,"next",check("l-pending","13.57",BEER,true),check("l-next","6.00",FOOD,true));f.history(later);
            time("2026-12-31T12:00:00Z");
            var interim=refresh(loc,later);assertEquals("PROVISIONAL",interim.path("state").asText());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM manager_toast_receipts WHERE location_id=? AND status='PENDING'",Integer.class,loc));
            assertEquals(19.57,interim.path("todayTotal").asDouble(),0.001);
            // Failed refresh retains last usable data and never consumes pending receipt.
            time("2026-12-31T12:05:00Z");f.orders.remove(later);
            mvc.perform(post(GENERAL+loc+"/refresh").param("date",later.toString()).with(csrf())).andExpect(status().isBadGateway());
            mvc.perform(get(GENERAL+loc+"/sales").param("date",later.toString())).andExpect(jsonPath("$.todayTotal").value(19.57))
                .andExpect(jsonPath("$.state").value("PROVISIONAL"));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM manager_toast_receipts WHERE location_id=? AND status='PENDING'",Integer.class,loc));
            time("2027-01-01T00:00:01Z");
            f.day(later,"next",check("l-pending","13.57",BEER,true),check("l-next","6.00",FOOD,true));
            var next=refresh(loc,later);assertEquals("FINAL",next.path("state").asText());assertEquals(1,next.path("carriedChecks").asInt());
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM manager_toast_receipts WHERE location_id=? AND status='PENDING'",Integer.class,loc));
            f.orders.remove(later);assertEquals(next,refresh(loc,later));
            verify(source,times(5)).open(anyString(),any()); // final reload is purely local
            mvc.perform(get(GENERAL+loc+"/period").param("start","2026-12-28")).andExpect(jsonPath("$.length()").value(14)).andExpect(jsonPath("$[2].state").value("FINAL"));
        }finally{reset(calendar);}
    }

    @Test void noCredentialLeakNoDuplicateMappingAndNoStartMoveAfterFinal()throws Exception{
        try{
            time("2026-12-30T12:00:00Z");long a=location(),b=location();var f=new Fixture();
            f.day(DAY,"guard",check("guard","2",FOOD,true));f.history(DAY);when(source.open(anyString(),any())).thenReturn(f);
            mvc.perform(put(ADMIN+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("same-provider",DAY,0,true))).andExpect(status().isOk());
            mvc.perform(put(ADMIN+b).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("same-provider",DAY,0,true))).andExpect(status().isConflict());
            mvc.perform(put(ADMIN+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("same-provider",DAY,0,false))).andExpect(status().isConflict());
            time("2026-12-31T00:00:10Z");refresh(a,DAY);
            time("2027-01-20T12:00:00Z"); // existing initial day may be older than setup window
            mvc.perform(put(ADMIN+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("same-provider",DAY,1,false))).andExpect(status().isOk());
            mvc.perform(put(ADMIN+a).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("other-provider",DAY,2,true))).andExpect(status().isConflict());
            verify(source,times(1)).open(anyString(),any());
        }finally{reset(calendar);}
    }
    @Test void scheduledOptInWaitsForCutoffThenPublishesOnlyOnce()throws Exception{
        try{
            time("2026-12-30T23:59:30Z");
            long location=location();
            var service=new ManagersToastService(db,tx,calendar,workspace,source,secrets,true);
            var fixture=new Fixture();fixture.day(DAY,"scheduled",check("scheduled-c","11.11",FOOD,true));fixture.history(DAY);
            when(source.open(anyString(),any())).thenReturn(fixture);
            mvc.perform(put(ADMIN+location).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(connection("scheduled-restaurant",DAY,0,true).replace("\"autoEnabled\":false","\"autoEnabled\":true"))).andExpect(status().isOk());
            assertTrue(service.dueReportsForTenant().isEmpty());verifyNoInteractions(source);
            time("2026-12-31T00:00:30Z");
            var candidate=new ManagersToastService.DueReport(location,DAY);
            assertEquals(List.of(candidate),service.dueReportsForTenant());
            service.runScheduledReport(candidate);assertEquals("FINAL",service.get(location,DAY).state());
            assertTrue(service.dueReportsForTenant().isEmpty());
            time("2027-01-01T00:00:30Z");
            assertEquals(List.of(new ManagersToastService.DueReport(location,DAY.plusDays(1))),service.dueReportsForTenant());
            service.runScheduledReport(candidate); // a queued duplicate must not read the new day
            verify(source,times(1)).open(anyString(),any());
        }finally{db.update("UPDATE manager_toast_configs SET auto_enabled=false WHERE restaurant_guid=?",id("scheduled-restaurant"));reset(calendar);}
    }

    @Test void concurrentReadLeaseBlocksSecondWorkerAndMaster()throws Exception{
        var started=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            time("2026-12-30T12:00:00Z");
            long location=location();var fixture=new Fixture();fixture.day(DAY,"concurrent",check("lease","5.55",FOOD,true));fixture.history(DAY);
            when(source.open(anyString(),any())).thenAnswer(call->{started.countDown();assertTrue(release.await(10,java.util.concurrent.TimeUnit.SECONDS));return fixture;});
            mvc.perform(put(ADMIN+location).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("concurrent-loc",DAY,0,true))).andExpect(status().isOk());
            mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf()).with(user("master").roles("MASTER"))).andExpect(status().isForbidden());
            var first=pool.submit(()->mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf()).with(user("operator").roles("USER")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertTrue(started.await(10,java.util.concurrent.TimeUnit.SECONDS));
            mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf())).andExpect(status().isConflict());
            release.countDown();assertTrue(first.get(15,java.util.concurrent.TimeUnit.SECONDS).contains("PROVISIONAL"));
            verify(source,times(1)).open(anyString(),any());
        }finally{release.countDown();pool.shutdownNow();reset(calendar);}
    }

    @Test void confirmedEmptyDaysRequireActualSuccessfulEmptyListAndUnblockFollowingFinalDate()throws Exception{
        try{
            time("2026-12-30T12:00:00Z");
            long location=location();var fixture=new Fixture();when(source.open(anyString(),any())).thenReturn(fixture);
            mvc.perform(put(ADMIN+location).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(connection("closed-day",DAY,0,true))).andExpect(status().isOk());
            String endpoint=ADMIN+location+"/confirm-empty";
            java.util.function.Function<LocalDate,String> body=d->json.createObjectNode().put("date",d.toString()).put("confirmed",true).put("reason","Synthetic verified closure in Sales Summary.").toString();
            mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.apply(DAY))).andExpect(status().isBadRequest());
            time("2026-12-31T00:01:00Z");
            mvc.perform(post(endpoint).with(csrf()).with(user("ordinary").roles("USER")).contentType(MediaType.APPLICATION_JSON).content(body.apply(DAY))).andExpect(status().isForbidden());
            mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf())).andExpect(status().isBadGateway());
            mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.apply(DAY))).andExpect(status().isOk()).andExpect(jsonPath("$.actor").value("toast-test@example.invalid"));
            time("2026-12-31T00:02:00Z");
            mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf())).andExpect(status().isBadGateway()); // historical unconfirmed
            mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.apply(DAY.minusWeeks(52)))).andExpect(status().isOk());
            time("2026-12-31T00:03:00Z");
            when(source.open(anyString(),any())).thenThrow(new ToastSalesCalculator.Hold("Synthetic connection failure."));
            mvc.perform(post(GENERAL+location+"/refresh").param("date",DAY.toString()).with(csrf())).andExpect(status().isBadGateway()); // approvals never mask provider failure
            mvc.perform(get(GENERAL+location+"/sales").param("date",DAY.toString())).andExpect(jsonPath("$.state").value("UNAVAILABLE"));
            time("2026-12-31T00:04:00Z");
            doReturn(fixture).when(source).open(anyString(),any());
            var empty=refresh(location,DAY);assertEquals("FINAL",empty.path("state").asText());assertEquals(0,empty.path("todayTotal").asDouble());
            assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM manager_toast_empty_days WHERE location_id=?",Integer.class,location));
            time("2027-01-01T00:01:00Z");
            LocalDate next=DAY.plusDays(1);fixture.day(next,"after-closure",check("after-closure","9.51",FOOD,true));fixture.history(next);
            var following=refresh(location,next);assertEquals("FINAL",following.path("state").asText());assertEquals(9.51,following.path("todayTotal").asDouble(),0.001);
        }finally{reset(calendar);}
    }

}
