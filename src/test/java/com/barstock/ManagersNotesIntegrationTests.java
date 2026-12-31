package com.barstock;

import com.barstock.model.AppUser;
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
    @BeforeEach void fixture(){
        if(users.findByEmail("managers-test@example.invalid").isEmpty()){
            var u=new AppUser();u.setEmail("managers-test@example.invalid");u.setName("Alex Example");u.setPasswordHash("synthetic-disabled");u.setRole("ADMIN");users.save(u);
        }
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
        b.putArray("completedTasks").add("TILLS").add("FIRE_ESCAPES");return b;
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
