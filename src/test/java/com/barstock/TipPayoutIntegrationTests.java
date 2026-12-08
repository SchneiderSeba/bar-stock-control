package com.barstock;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser
class TipPayoutIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode postJson(String path,String body) throws Exception {
        return json.readTree(mvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    @Test void weeklyPoolsRoundAndReconcileAndLockAfterConfirmation() throws Exception {
        long floor=postJson("/api/tips/employees","{\"name\":\"Floor test\",\"team\":\"FLOOR\",\"active\":true}").get("id").asLong();
        long kitchen=postJson("/api/tips/employees","{\"name\":\"Kitchen test\",\"team\":\"KITCHEN\",\"active\":true}").get("id").asLong();
        long manager=postJson("/api/tips/employees","{\"name\":\"Manager test\",\"team\":\"MANAGER\",\"active\":true}").get("id").asLong();
        long id=postJson("/api/tips/periods","{\"startDate\":\"2030-01-07\"}").get("id").asLong();
        String base="/api/tips/periods/"+id;
        mvc.perform(put(base+"/days").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"day\":\"2030-01-07\",\"cash\":100}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(2));
        for(long employee:new long[]{floor,kitchen,manager})mvc.perform(put(base+"/hours").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"day\":\"2030-01-07\",\"employeeId\":"+employee+",\"hours\":10}"))
            .andExpect(status().isOk());
        mvc.perform(post(base+"/confirm").with(csrf())).andExpect(status().isOk())
            .andExpect(jsonPath("$.week1.floorPool").value(85)).andExpect(jsonPath("$.week1.kitchenPool").value(15))
            .andExpect(jsonPath("$.week1.rounded").value(100)).andExpect(jsonPath("$.week1.remainder").value(0))
            .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(put(base+"/days").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"day\":\"2030-01-07\",\"cash\":50}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post(base+"/pay").with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
    }
    @Test void recordedShiftsPrefillOnlyMissingTipHours() throws Exception {
        long floor=postJson("/api/tips/employees","{\"name\":\"Shift floor\",\"team\":\"FLOOR\",\"active\":true}").get("id").asLong();
        long kitchen=postJson("/api/tips/employees","{\"name\":\"Shift kitchen\",\"team\":\"KITCHEN\",\"active\":true}").get("id").asLong();
        long period=postJson("/api/tips/periods","{\"startDate\":\"2030-01-21\"}").get("id").asLong();
        String shift="/api/general/shifts";
        mvc.perform(put(shift).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"employeeId\":"+floor+",\"day\":\"2030-01-21\",\"hours\":8}"))
            .andExpect(status().isOk());
        mvc.perform(put(shift).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"employeeId\":"+kitchen+",\"day\":\"2030-01-21\",\"hours\":5}"))
            .andExpect(status().isOk());
        mvc.perform(put(shift).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"employeeId\":"+floor+",\"day\":\"2030-01-21\",\"hours\":25}"))
            .andExpect(status().isBadRequest());
        mvc.perform(get(shift).param("startDate","2030-01-21").param("endDate","2030-02-03"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(put("/api/tips/periods/"+period+"/hours").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"day\":\"2030-01-21\",\"employeeId\":"+floor+",\"hours\":3}"))
            .andExpect(status().isOk());
        for(int i=0;i<2;i++)mvc.perform(post("/api/tips/periods/"+period+"/import-shifts").with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.hours.length()").value(2));
        JsonNode result=json.readTree(mvc.perform(get("/api/tips/periods")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get(0);
        for(JsonNode hours:result.get("hours")){
            if(hours.get("employeeId").asLong()==floor)org.junit.jupiter.api.Assertions.assertEquals(3,hours.get("hours").asInt());
            if(hours.get("employeeId").asLong()==kitchen)org.junit.jupiter.api.Assertions.assertEquals(5,hours.get("hours").asInt());
        }
    }
    @Test void laborEmployeesAndTargetsPersistAndValidatePeriodBoundaries() throws Exception {
        JsonNode employee=postJson("/api/general/employees","{\"name\":\"Alex\",\"team\":\"FLOOR\",\"sector\":\"BAR\",\"position\":\"Bartender\",\"email\":\"alex@example.com\",\"phone\":\"123\",\"hourlyCost\":18.50,\"active\":true}");
        long id=employee.get("id").asLong();
        mvc.perform(put("/api/general/employees/"+id).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Alex\",\"team\":\"FLOOR\",\"sector\":\"MANAGERS\",\"position\":\"Lead\",\"hourlyCost\":20,\"active\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.position").value("Lead"));
        mvc.perform(get("/api/general/employees/"+id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.sector").value("MANAGERS")).andExpect(jsonPath("$.hourlyCost").value(20));
        mvc.perform(put("/api/general/labor-targets").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"periodType\":\"WEEK\",\"startDate\":\"2031-01-06\",\"expectedHours\":120}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.expectedHours").value(120));
        mvc.perform(put("/api/general/labor-targets").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"periodType\":\"WEEK\",\"startDate\":\"2031-01-07\",\"expectedHours\":120}"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/general/labor-targets").param("startDate","2031-01-01").param("endDate","2031-01-31"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].startDate").value("2031-01-06"));
    }
}
