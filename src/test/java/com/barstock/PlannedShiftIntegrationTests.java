package com.barstock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser
class PlannedShiftIntegrationTests {
    private static final String BASE="/api/general/planned-shifts";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private String payload(long employee,String from,String to,Long version){
        return """
            {"employeeId":%d,"startsAt":"%s","endsAt":"%s","version":%s,"note":"Test"}
            """.formatted(employee,from,to,version==null?"null":version.toString());
    }
    private long employee() throws Exception {
        return json.readTree(mvc.perform(post("/api/tips/employees").with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Plan test\",\"team\":\"FLOOR\",\"active\":true}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    @Test void planOvernightAndSplitWithoutChangingRecordedHours() throws Exception {
        long employee=employee();
        var original=payload(employee,"2034-05-01T18:00","2034-05-02T00:30",null);
        JsonNode created=json.readTree(mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(original))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.plannedMinutes").value(390)).andReturn().getResponse().getContentAsString());
        long id=created.path("id").asLong(), revision=created.path("version").asLong();
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isConflict());
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(payload(employee,"2034-05-02T00:00","2034-05-02T02:00",null))).andExpect(status().isConflict());
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(payload(employee,"2034-05-02T00:30","2034-05-02T02:00",null))).andExpect(status().isCreated());
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(payload(employee,"2034-05-01T13:00","2034-05-01T16:00",null))).andExpect(status().isCreated());
        mvc.perform(put("/api/general/shifts").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"employeeId\":"+employee+",\"day\":\"2034-05-01\",\"hours\":3.5}")).andExpect(status().isOk());
        var changed=payload(employee,"2034-05-01T17:00","2034-05-02T00:30",revision);
        JsonNode updated=json.readTree(mvc.perform(put(BASE+"/"+id).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed))
            .andExpect(status().isOk()).andExpect(jsonPath("$.plannedMinutes").value(450)).andReturn().getResponse().getContentAsString());
        assertTrue(updated.path("version").asLong()>revision);
        mvc.perform(put(BASE+"/"+id).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(changed)).andExpect(status().isConflict());
        mvc.perform(delete(BASE+"/"+id).with(csrf()).param("employeeId",""+employee).param("version",""+revision)).andExpect(status().isConflict());
        mvc.perform(delete(BASE+"/"+id).with(csrf()).param("employeeId",""+employee).param("version",updated.path("version").asText())).andExpect(status().isOk());
        mvc.perform(get(BASE).param("startDate","2034-05-01").param("endDate","2034-05-02"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/general/shifts").param("startDate","2034-05-01").param("endDate","2034-05-02"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].hours").value(3.5));
    }
    @Test void rejectInvalidIntervalsAndInactiveEmployee() throws Exception {
        long employee=employee();
        for(String to:new String[]{"2035-02-01T10:00","2035-02-02T10:01","2035-02-01T10:00:30"}){
            mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(payload(employee,"2035-02-01T10:00",to,null))).andExpect(status().isBadRequest());
        }
        // Europe/Dublin spring transition on Sunday 25 March 2035.
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(payload(employee,"2035-03-25T01:30","2035-03-25T03:00",null))).andExpect(status().isBadRequest());
        mvc.perform(put("/api/tips/employees/"+employee).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Plan test\",\"team\":\"FLOOR\",\"active\":false}")).andExpect(status().isOk());
        mvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(payload(employee,"2035-02-01T10:00","2035-02-01T16:00",null))).andExpect(status().isBadRequest());
    }
}
