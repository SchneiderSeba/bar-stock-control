package com.barstock;

import com.fasterxml.jackson.databind.*;
import com.barstock.model.TipPeriod;
import com.barstock.repository.TipPeriodRepository;
import static org.junit.jupiter.api.Assertions.*;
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
    @Autowired TipPeriodRepository periods;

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
        JsonNode result=readPeriod(period);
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
    @Test void confirmedSnapshotsKeepTheBookedPayoutAndNarrowEditsKeepTheProfile() throws Exception {
        String day = "2032-01-05";
        long id = seedCashRegressionPeriod(day);
        String base = "/api/tips/periods/" + id;
        JsonNode confirmed = json.readTree(mvc.perform(post(base + "/confirm").with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.week1.rounded").value(95))
                .andExpect(jsonPath("$.week1.remainder").value(4.99)).andExpect(jsonPath("$.calculationVersion").value("precise-notes-v2"))
                .andExpect(jsonPath("$.reconstructed").value(false)).andReturn().getResponse().getContentAsString());
        long employee = confirmed.get("payouts").get(0).get("employeeId").asLong();
        String narrow = "/api/tips/employees/" + employee;
        String full = "/api/general/employees/" + employee;
        mvc.perform(put(narrow).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Till 5 hours","team":"FLOOR","active":false}
                        """)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get(full)).andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("0875550000"))
                .andExpect(jsonPath("$.sector").value("BAR")).andExpect(jsonPath("$.hourlyCost").value(18.5));
        mvc.perform(put(narrow).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Renamed","team":"FLOOR","active":false}
                        """)).andExpect(status().isBadRequest());
        mvc.perform(put(full).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Till 5 hours","team":"KITCHEN","sector":"BAR","active":false}
                        """)).andExpect(status().isBadRequest());

        mvc.perform(post(base + "/confirm").with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(post(base + "/pay").with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        JsonNode paid = readPeriod(id);
        assertEquals(confirmed.get("week1"), paid.get("week1"));
        assertEquals(confirmed.get("payouts"), paid.get("payouts"));
        assertNotNull(periods.findById(id).orElseThrow().getPayoutSnapshot());
    }

    @Test void legacyClosedAmountsAreNotSilentlyRecalculatedWithTheNewRule() throws Exception {
        long id = seedCashRegressionPeriod("2032-01-19");
        TipPeriod old = periods.findById(id).orElseThrow();
        old.setStatus(TipPeriod.Status.PAID);
        periods.save(old);
        JsonNode before = readPeriod(id);
        assertEquals("legacy-notes-v1", before.get("calculationVersion").textValue());
        assertTrue(before.get("reconstructed").booleanValue());
        assertEquals(100.0, before.get("week1").get("rounded").asDouble());
        assertEquals(-0.01, before.get("week1").get("remainder").asDouble());

        assertEquals("PAID", before.get("status").textValue());
        // A separate historically confirmed period without cash remains payable and retains its origin marker.
        long validId = postJson("/api/tips/periods", "{\"startDate\":\"2032-02-02\"}").get("id").asLong();
        TipPeriod valid = periods.findById(validId).orElseThrow();
        valid.setStatus(TipPeriod.Status.CONFIRMED);
        periods.save(valid);
        mvc.perform(post("/api/tips/periods/" + validId + "/pay").with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.reconstructed").value(true));
        assertNotNull(periods.findById(validId).orElseThrow().getPayoutSnapshot());

        // Recreate the state of a not-yet-paid legacy period; an invalid result stays confirmed.
        old.setStatus(TipPeriod.Status.CONFIRMED);
        periods.save(old);
        mvc.perform(post("/api/tips/periods/" + id + "/pay").with(csrf())).andExpect(status().isBadRequest());
        JsonNode stillConfirmed = readPeriod(id);
        assertEquals("CONFIRMED", stillConfirmed.get("status").textValue());
        assertEquals(before.get("week1"), stillConfirmed.get("week1"));
        assertEquals(before.get("payouts"), stillConfirmed.get("payouts"));
        assertNull(periods.findById(id).orElseThrow().getPayoutSnapshot());
    }

    private JsonNode readPeriod(long id) throws Exception {
        JsonNode body = json.readTree(mvc.perform(get("/api/tips/periods")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        for (JsonNode candidate : body) if (candidate.get("id").asLong() == id) return candidate;
        throw new AssertionError("Missing period " + id);
    }

    private long seedCashRegressionPeriod(String day) throws Exception {
        long id = postJson("/api/tips/periods", json.writeValueAsString(java.util.Map.of("startDate", day))).get("id").asLong();
        String base = "/api/tips/periods/" + id;
        mvc.perform(put(base + "/days").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("day", day, "cash", new java.math.BigDecimal("99.99")))))
                .andExpect(status().isOk());
        long employee = postJson("/api/general/employees", """
                {"name":"Till 5 hours","team":"FLOOR","sector":"BAR","phone":"0875550000","hourlyCost":18.5,"active":true}
                """).get("id").asLong();
        putHours(base, day, employee, 5);
        for (int n : new int[]{6, 6, 8}) {
            String team = n == 8 ? "KITCHEN" : "FLOOR";
            long next = postJson("/api/tips/employees", json.writeValueAsString(java.util.Map.of(
                    "name", "Till " + n + " hours", "team", team, "active", true))).get("id").asLong();
            putHours(base, day, next, n);
        }
        return id;
    }

    private void putHours(String base, String day, long employee, int hours) throws Exception {
        mvc.perform(put(base + "/hours").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("day", day, "employeeId", employee, "hours", hours))))
                .andExpect(status().isOk());
    }
}
