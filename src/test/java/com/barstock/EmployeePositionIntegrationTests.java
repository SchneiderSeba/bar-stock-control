package com.barstock;

import com.barstock.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=${BARSTOCK_TEST_JDBC:jdbc:h2:mem:employee-position-catalog;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}")
@AutoConfigureMockMvc @WithMockUser(roles="ADMIN")
class EmployeePositionIntegrationTests {
    private static final String PATH="/api/general/employees";
    private static final List<String> EXPECTED=List.of("Bartender","Waiter","Cleaner","Commi Chef","Sub Chef","Kitchen Porter","Bar Manager","FOH Supervisor","Bar Supervisor","General Manager","Pub Manager");
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired UserRepository users;
    private String body(String position)throws Exception{
        Map<String,Object> fields=new LinkedHashMap<>();fields.put("name","Synthetic worker");fields.put("team","FLOOR");fields.put("sector","FLOOR");fields.put("position",position);fields.put("phone","00000");fields.put("active",true);return json.writeValueAsString(fields);
    }
    @Test void catalogAllowsExactlySpecifiedLabelsAndRejectsArbitraryCreateOrUpdate() throws Exception {
        mvc.perform(get(PATH+"/positions")).andExpect(status().isOk()).andExpect(content().json(json.writeValueAsString(EXPECTED),true));
        long before=users.count();
        for(String bad:new String[]{"Other role","Server","Head Chef","waiter","",null})
          mvc.perform(post(PATH).with(csrf()).contentType("application/json").content(body(bad))).andExpect(status().isBadRequest());
        assertEquals(before,users.count(),"Rejected profiles must not create placeholder accounts");
        for(String label:EXPECTED)
            mvc.perform(post(PATH).with(csrf()).contentType("application/json").content(body(label))).andExpect(status().isCreated()).andExpect(jsonPath("$.position").value(label));
    }
    @Test void unknownHistoricalLabelCanRemainOnItsOwnProfileOrBeExplicitlyResolved() throws Exception {
        var row=json.readTree(mvc.perform(post(PATH).with(csrf()).contentType("application/json").content(body("Waiter"))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long id=row.path("id").asLong(),userId=row.path("userId").asLong();
        // Represents an unknown legacy position moved by V17; never create a free-text label through HTTP.
        db.update("UPDATE tip_employee SET position=NULL, legacy_position=? WHERE id=?","Historical title",id);
        mvc.perform(get(PATH+"/"+id)).andExpect(status().isOk()).andExpect(jsonPath("$.position").value("Historical title")).andExpect(jsonPath("$.legacyPosition").value(true));
        mvc.perform(put(PATH+"/"+id).with(csrf()).contentType("application/json").content(body("Historical title"))).andExpect(status().isOk()).andExpect(jsonPath("$.position").value("Historical title"));
        for(String bad:new String[]{"Other role","",null})mvc.perform(put(PATH+"/"+id).with(csrf()).contentType("application/json").content(body(bad))).andExpect(status().isBadRequest());
        mvc.perform(put(PATH+"/"+id).with(csrf()).contentType("application/json").content(body("Bar Manager"))).andExpect(status().isOk()).andExpect(jsonPath("$.position").value("Bar Manager"))
          .andExpect(jsonPath("$.legacyPosition").value(false)).andExpect(jsonPath("$.userId").value(userId)).andExpect(jsonPath("$.team").value("FLOOR"));
        assertEquals("EMPLOYEE",users.findById(userId).orElseThrow().getRole());
        assertNull(db.queryForObject("SELECT legacy_position FROM tip_employee WHERE id=?",String.class,id));
        mvc.perform(put(PATH+"/"+id).with(csrf()).contentType("application/json").content(body("Historical title"))).andExpect(status().isBadRequest());
        // The narrow tip contract still cannot replace the position, even with an injected field.
        mvc.perform(put("/api/tips/employees/"+id).with(csrf()).contentType("application/json")
          .content("{\"name\":\"Synthetic worker\",\"team\":\"FLOOR\",\"active\":true,\"position\":\"Injected role\"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.position").value("Bar Manager"));
    }
}
