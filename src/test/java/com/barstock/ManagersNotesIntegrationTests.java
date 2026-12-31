package com.barstock;

import com.barstock.model.AppUser;
import com.barstock.model.ManagersNote;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.model.TipEmployee;
import com.barstock.repository.UserRepository;
import com.barstock.repository.ManagersNoteRepository;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import java.time.LocalDate;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser(username="managers-test@example.invalid",roles="ADMIN")
class ManagersNotesIntegrationTests {
    private static final String BASE="/api/general/managers-notes";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ManagersNoteRepository reports;
    @Autowired BusinessCalendar calendar;
    @Autowired TipEmployeeRepository employees;
    private long managerId;
    @BeforeEach void fixture()throws Exception{
        if(users.findByEmail("managers-test@example.invalid").isEmpty()){
            var u=new AppUser();u.setEmail("managers-test@example.invalid");u.setName("Alex Example");u.setPasswordHash("synthetic-disabled");u.setRole("ADMIN");users.save(u);
        }
        managerId=employee("Alex Manager","MANAGERS","FLOOR",true);
    }
    long employee(String name,String sector,String team,boolean active)throws Exception{
        return json.readTree(mvc.perform(post("/api/general/employees").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.createObjectNode().put("name",name).put("position","FOH Supervisor").put("sector",sector).put("team",team).put("active",active).toString()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    long location(String name)throws Exception{
        return json.readTree(mvc.perform(post("/api/locations").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.createObjectNode().put("name",name).put("address","Synthetic street").toString())).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString()).path("id").asLong();
    }
    ObjectNode input(long revision,String text){
        var b=json.createObjectNode().put("revision",revision);var sections=b.putArray("sections");
        var note=sections.addObject().put("key","OPENING").put("responsible","Synthetic manager").putArray("notes").addObject();
        note.put("id","0e587281-ff87-44b4-8eac-13893c76b423").put("text",text).put("author","Forged actor").put("initials","XX");
        sections.addObject().put("key","CLOSING").put("responsible","").putArray("notes");
        sections.addObject().put("key","KITCHEN").put("responsible","Synthetic chef").putArray("notes");
        b.putArray("completedTasks").add("TILLS").add("FIRE_ESCAPES");
        var assignments=b.putArray("taskAssignments");assignments.addObject().put("key","TILLS").put("managerId",managerId);assignments.addObject().put("key","FIRE_ESCAPES").put("managerId",managerId);return b;
    }
    JsonNode save(String path,ObjectNode body)throws Exception{
        return json.readTree(mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test void draftAttributionRetryConflictFinalizationAndPeriodHistory()throws Exception{
        long loc=location("Example note location"),other=location("Separate note location");
        LocalDate day=calendar.today().minusDays(1);String path=BASE+"/"+loc+"/"+day;
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.id").isEmpty()).andExpect(jsonPath("$.revision").value(0))
            .andExpect(jsonPath("$.sections.length()").value(3)).andExpect(jsonPath("$.checklist.length()").value(14));
        var original=save(path,input(0,"Keep this note"));long id=original.path("id").asLong();
        assertEquals(1,original.path("revision").asLong());assertEquals("Alex Example",original.path("sections").get(0).path("notes").get(0).path("author").asText());
        assertEquals("AE",original.path("sections").get(0).path("notes").get(0).path("initials").asText());
        var checks=original.path("checklist");assertEquals("Alex Example",checks.get(1).path("author").asText());assertFalse(checks.get(1).path("completedAt").isNull());
        assertEquals("Alex Manager",checks.get(1).path("managerName").asText());assertEquals("AM",checks.get(1).path("managerInitials").asText());
        assertEquals(managerId,checks.get(1).path("managerId").asLong());assertEquals(users.findByEmail("managers-test@example.invalid").orElseThrow().getId().longValue(),checks.get(1).path("recordedById").asLong());
        assertEquals(id,save(path,input(0,"Keep this note")).path("id").asLong());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(0,"Stale replacement").toString())).andExpect(status().isConflict());
        var updated=save(path,input(1,"Updated note"));assertEquals(2,updated.path("revision").asLong());
        assertEquals(checks.get(1).path("completedAt").asText(),updated.path("checklist").get(1).path("completedAt").asText());
        assertEquals(1,reports.findByLocationIdAndDateBetweenOrderByDateAsc(loc,day,day).size());
        mvc.perform(post(path+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1}")).andExpect(status().isConflict());
        mvc.perform(post(path+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("FINALIZED")).andExpect(jsonPath("$.revision").value(3)).andExpect(jsonPath("$.finalizedBy").value("Alex Example"));
        mvc.perform(post(path+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(3));
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(3,"Should not replace finalized").toString())).andExpect(status().isConflict());
        mvc.perform(get(BASE).param("locationId",""+loc).param("startDate",calendar.weekStart(day).toString())).andExpect(status().isOk())
            .andExpect(jsonPath("$.days.length()").value(1)).andExpect(jsonPath("$.days[0].state").value("FINALIZED")).andExpect(jsonPath("$.days[0].completedTasks").value(2));
        mvc.perform(get(BASE+"/"+other+"/"+day)).andExpect(jsonPath("$.id").isEmpty());
        mvc.perform(put("/api/locations/"+loc).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed location\",\"address\":\"Synthetic street\"}")).andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(jsonPath("$.locationName").value("Example note location"));
    }
    @Test void rejectsInvalidInputAndFutureEditsAndAllowsOnlyAuthorizedLocations()throws Exception{
        long loc=location("Validation example");var day=calendar.today();String path=BASE+"/"+loc+"/"+day;
        mvc.perform(get(path).with(user("notes-reader").roles("USER"))).andExpect(status().isOk());
        mvc.perform(get(BASE+"/locations").with(user("notes-reader").roles("USER"))).andExpect(status().isOk());
        mvc.perform(get(BASE+"/999999999/"+day)).andExpect(status().isNotFound());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(0," ").toString())).andExpect(status().isBadRequest());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(0,"Private validation fixture".repeat(80)).toString())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Revisa los datos del informe."));
        var invalid=input(0,"Valid");invalid.withArray("completedTasks").add("UNKNOWN");
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid.toString())).andExpect(status().isBadRequest());
        invalid=input(0,"Valid");((ObjectNode)invalid.path("sections").get(1)).put("key","OPENING");
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid.toString())).andExpect(status().isBadRequest());
        mvc.perform(put(BASE+"/"+loc+"/"+day.plusDays(1)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(0,"No future edits").toString())).andExpect(status().isBadRequest());
        mvc.perform(get(BASE).param("locationId",""+loc).param("startDate",calendar.weekStart(day).plusDays(1).toString())).andExpect(status().isBadRequest());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(input(0,"Missing CSRF").toString())).andExpect(status().isForbidden());
    }
    @Test void managementSectorIsIndependentOfTipsAndAssignmentsRejectInvalidOrForgedIds()throws Exception{
        long duplicate=employee("Andrew Manager","MANAGERS","KITCHEN",true),inactive=employee("Inactive Manager","MANAGERS","FLOOR",false),notManagement=employee("Floor Lead","FLOOR","MANAGER",true);
        var choices=json.readTree(mvc.perform(get(BASE+"/managers")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var seen=new java.util.HashMap<Long,String>();choices.forEach(e->seen.put(e.path("id").asLong(),e.path("initials").asText()));
        assertEquals("AM",seen.get(managerId));assertEquals("AM",seen.get(duplicate));assertFalse(seen.containsKey(inactive));assertFalse(seen.containsKey(notManagement));
        long loc=location("Assignment validation");String path=BASE+"/"+loc+"/"+calendar.today();
        for(long bad:new long[]{inactive,notManagement,999999999L}){
            var body=input(0,"Rejected");((ObjectNode)body.path("taskAssignments").get(0)).put("managerId",bad);
            mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body.toString())).andExpect(status().isBadRequest());
        }
        var old=input(0,"Old payload");old.remove("taskAssignments");
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(old.toString())).andExpect(status().isBadRequest());
        var missing=input(0,"Missing manager");missing.withArray("taskAssignments").removeAll();
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(missing.toString())).andExpect(status().isBadRequest());
        var valid=input(0,"Valid choice");((ObjectNode)valid.path("taskAssignments").get(0)).put("managerId",duplicate).put("managerName","Forged name").put("managerInitials","XX");
        var saved=save(path,valid);assertEquals("Andrew Manager",saved.path("checklist").get(8).path("managerName").asText());
        var oldClient=input(1,"Old edit");oldClient.remove("taskAssignments");assertEquals(duplicate,save(path,oldClient).path("checklist").get(8).path("managerId").asLong());
        oldClient.put("revision",2);oldClient.withArray("completedTasks").remove(0);
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(oldClient.toString())).andExpect(status().isConflict());
    }
    @Test void savedManagerSnapshotSurvivesRenamingAndDeactivationAndOnlyExplicitChangeReplacesIt()throws Exception{
        long loc=location("Snapshot validation");String path=BASE+"/"+loc+"/"+calendar.today();
        var saved=save(path,input(0,"Initial"));var prior=saved.path("checklist").get(8);var person=employees.findById(managerId).orElseThrow();
        person.setName("Renamed Manager");person.setActive(false);employees.saveAndFlush(person);
        assertEquals(saved,save(path,input(0,"Initial"))); // identical retry after staff changes
        var edited=save(path,input(1,"Other notes"));assertEquals(prior,edited.path("checklist").get(8));
        var cleared=input(2,"Other notes");cleared.withArray("completedTasks").remove(0);cleared.withArray("taskAssignments").remove(0);
        var clear=save(path,cleared);assertFalse(clear.path("checklist").get(8).path("completed").asBoolean());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(input(3,"No inactive reassign").toString())).andExpect(status().isBadRequest());
        long replacement=employee("Replacement Manager","MANAGERS","KITCHEN",true);var replace=input(3,"Other notes");((ObjectNode)replace.path("taskAssignments").get(0)).put("managerId",replacement);
        var reassigned=save(path,replace);assertEquals("Replacement Manager",reassigned.path("checklist").get(8).path("managerName").asText());assertEquals("Alex Manager",reassigned.path("checklist").get(1).path("managerName").asText());
        mvc.perform(post(path+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":4}")).andExpect(status().isOk());
        mvc.perform(put(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(replace.put("revision",5).toString())).andExpect(status().isConflict());
    }
    @Test void legacyDraftRetainsHistoricalAttributionAndOmittedFieldsUntilExplicitAssignment()throws Exception{
        long loc=location("Legacy attribution");var day=calendar.today();String path=BASE+"/"+loc+"/"+day;
        var blank=json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var original=json.createObjectNode();original.set("sections",blank.path("sections"));original.set("checklist",blank.path("checklist"));
        ((ObjectNode)original.path("checklist").get(8)).put("completed",true).put("author","Former Actor").put("initials","FA").put("completedAt","2026-01-01T10:00:00Z");
        var row=new ManagersNote(loc,"Legacy attribution",day,original.toString());row.edit(original.toString());reports.saveAndFlush(row);
        var before=json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("checklist").get(8);
        assertEquals("Former Actor",before.path("author").asText());assertFalse(before.has("managerId"));assertFalse(before.has("managerName"));
        var body=input(1,"Historical edit");body.withArray("completedTasks").remove(1);body.remove("taskAssignments");
        assertEquals(before,save(path,body).path("checklist").get(8));
        body.put("revision",2);body.putArray("taskAssignments");assertEquals(before,save(path,body).path("checklist").get(8));
        body.withArray("taskAssignments").addObject().put("key","TILLS").put("managerId",managerId);
        assertEquals("Alex Manager",save(path,body).path("checklist").get(8).path("managerName").asText());
    }
    @Test void renamedClosingTaskUpdatesEditableDraftsButNotHistoricalFinalizedSnapshots()throws Exception{
        long loc=location("Closing label history");var day=calendar.today().minusDays(2);String path=BASE+"/"+loc+"/"+day;
        var blank=json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("CASH_BAGGED",blank.path("checklist").get(13).path("key").asText());
        assertEquals("Aprobation of Daily Hs",blank.path("checklist").get(13).path("label").asText());
        var content=json.createObjectNode();content.set("sections",blank.path("sections"));content.set("checklist",blank.path("checklist"));
        ((ObjectNode)content.path("checklist").get(13)).put("label","Cash dated, bagged and initialed").put("completed",true)
            .put("author","Historical Actor").put("initials","HA").put("completedAt","2026-01-01T10:00:00Z");
        var oldDraft=new ManagersNote(loc,"Closing label history",day,content.toString());oldDraft.edit(content.toString());reports.saveAndFlush(oldDraft);
        var oldFinal=new ManagersNote(loc,"Closing label history",day.minusDays(1),content.toString());oldFinal.edit(content.toString());
        oldFinal.finalizeReport("Historical Finalizer",java.time.Instant.parse("2026-01-01T11:00:00Z"));reports.saveAndFlush(oldFinal);
        var projected=json.readTree(mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("checklist").get(13);
        assertEquals("Aprobation of Daily Hs",projected.path("label").asText());assertEquals("Historical Actor",projected.path("author").asText());
        assertEquals("HA",projected.path("initials").asText());assertTrue(projected.path("completed").asBoolean());
        assertEquals(content.toString(),reports.findById(oldDraft.getId()).orElseThrow().getContent(),"GET must not mutate historic draft JSON");
        mvc.perform(get(BASE+"/"+loc+"/"+day.minusDays(1))).andExpect(status().isOk())
            .andExpect(jsonPath("$.checklist[13].label").value("Cash dated, bagged and initialed"));
        mvc.perform(post(path+"/finalize").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
            .andExpect(jsonPath("$.checklist[13].label").value("Aprobation of Daily Hs"))
            .andExpect(jsonPath("$.checklist[13].author").value("Historical Actor"));
        assertTrue(reports.findById(oldDraft.getId()).orElseThrow().getContent().contains("Aprobation of Daily Hs"));
        assertEquals(content.toString(),reports.findById(oldFinal.getId()).orElseThrow().getContent());
    }
    @Test void simultaneousIdenticalCreationReturnsSamePersistedRevision()throws Exception{
        long loc=location("Concurrency example");var day=calendar.today();String path=BASE+"/"+loc+"/"+day;
        String body=input(0,"Simultaneous retry").toString();var go=new CountDownLatch(1);
        Callable<JsonNode> request=()->{go.await(5,TimeUnit.SECONDS);return json.readTree(mvc.perform(put(path)
            .with(user("managers-test@example.invalid").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());};
        var pool=Executors.newFixedThreadPool(2);
        try{var left=pool.submit(request);var right=pool.submit(request);go.countDown();var a=left.get(20,TimeUnit.SECONDS);var b=right.get(20,TimeUnit.SECONDS);
            assertEquals(a.path("id"),b.path("id"));assertEquals(1,a.path("revision").asLong());assertEquals(1,b.path("revision").asLong());
        }finally{pool.shutdownNow();}
    }
}
