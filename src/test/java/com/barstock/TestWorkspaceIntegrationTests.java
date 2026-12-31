package com.barstock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=${BARSTOCK_TEST_JDBC:jdbc:h2:mem:barstock-isolation;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}")
@AutoConfigureMockMvc
class TestWorkspaceIntegrationTests {
    private static final String CONTROL = "/api/admin/test-data";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void onlyAdminsCanAccessAndChangesNeverCrossWorkspaces() throws Exception {
        mvc.perform(get(CONTROL)).andExpect(status().isUnauthorized());
        mvc.perform(post(CONTROL).with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(delete(CONTROL).with(csrf()).with(user("regular").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/products").header("X-BarStock-Workspace", "demo").with(user("regular")))
            .andExpect(status().isForbidden());
        mvc.perform(admin(get("/api/products")).header("X-BarStock-Workspace", "unrecognized"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/sales-reports/1/file").param("barstockDemo","1").with(user("regular")))
            .andExpect(status().isForbidden());

        mvc.perform(admin(delete(CONTROL)).with(csrf())).andExpect(status().isOk());
        var existing = getJson(admin(get("/api/products")));
        if (java.util.stream.StreamSupport.stream(existing.spliterator(), false)
                .noneMatch(product -> "BS-DEMO-KEG".equals(product.path("sku").asText()))) {
            mvc.perform(admin(post("/api/products")).with(csrf()).contentType("application/json").content("""
              {"sku":"BS-DEMO-KEG","name":"Real record with matching SKU","category":"Test","unit":"bottle","minimumStock":0,"sellingPrice":12,"active":true}
              """)).andExpect(status().isCreated());
        }
        var real = getJson(admin(get("/api/products")));
        var realInventory = getJson(admin(get("/api/invoices")));
        mvc.perform(admin(post("/api/locations")).with(csrf()).contentType("application/json").content(
            "{\"name\":\"Real test location\",\"address\":\"Real test address\"}")).andExpect(status().isCreated());
        var realLocations=getJson(admin(get("/api/locations")));
        var realUsers = getJson(admin(get("/api/admin/users")));
        var realEmployees = getJson(admin(get("/api/general/employees")));
        var realStats = getJson(admin(get("/api/dashboard")));
        mvc.perform(admin(post(CONTROL)).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.generated").value(true));
        mvc.perform(admin(post(CONTROL)).with(csrf())).andExpect(status().isOk());
        mvc.perform(demo(get("/api/dashboard"))).andExpect(status().isOk()).andExpect(jsonPath("$.productCount").value(4))
            .andExpect(jsonPath("$.lowStockCount").value(1));
        var samples = getJson(demo(get("/api/products")));
        assertEquals(4, samples.size());
        for (var product : samples) {
            mvc.perform(demo(get("/api/products/"+product.get("id").asLong()+"/movements")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].movementType").isString());
        }
        var report = getJson(demo(get("/api/sales-reports"))).get(0);
        mvc.perform(admin(get("/api/sales-reports/"+report.get("id").asLong()+"/file")).param("barstockDemo", "1"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")));
        assertEquals(2, getJson(demo(get("/api/suppliers"))).size());
        assertEquals(2, getJson(demo(get("/api/locations"))).size());
        assertEquals(2, getJson(demo(get("/api/invoices"))).size());
        var pending = getJson(demo(get("/api/invoices/page").param("status", "PENDING"))).path("items").get(0);
        mvc.perform(demo(post("/api/invoices/" + pending.path("id").asLong() + "/payment")).with(csrf())
                .contentType("application/json").content("""
                    {"paymentDate":"%s","expectedTotal":%s,"reference":"DEMO-ONLY","confirmed":true}
                    """.formatted(LocalDate.now(ZoneId.of("Europe/Dublin")), pending.path("total").asText())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recordedBy").value("admin"));
        assertEquals(2, getJson(demo(get("/api/invoices/page").param("status", "PAID"))).path("items").size());
        assertEquals(samples, getJson(demo(get("/api/products"))));
        assertEquals(realInventory, getJson(admin(get("/api/invoices"))));

        var demoProduct = java.util.stream.StreamSupport.stream(samples.spliterator(), false)
                .filter(p -> p.path("stock").asDouble() >= 2).findFirst().orElseThrow();
        long demoId=demoProduct.path("id").asLong();
        String stockIntent = """
            {"requestId":"%s","quantity":-2,"reason":"Demo adjustment","expectedActor":"admin"}
            """.formatted(java.util.UUID.randomUUID());
        var adjusted = getJson(demo(post("/api/products/"+demoId+"/adjust/idempotent")).with(csrf())
            .contentType("application/json").content(stockIntent));
        assertEquals(adjusted,getJson(demo(post("/api/products/"+demoId+"/adjust/idempotent")).with(csrf())
            .contentType("application/json").content(stockIntent)));
        var demoAfter = getJson(demo(get("/api/products/"+demoId)));
        assertEquals(demoProduct.path("stock").asDouble()-2,demoAfter.path("stock").asDouble(),0);
        assertEquals(real,getJson(admin(get("/api/products"))));

        assertEquals(2, getJson(demo(get("/api/recipes"))).size());
        assertEquals(3, getJson(demo(get("/api/sales-reports"))).size());
        assertEquals(3, getJson(demo(get("/api/general/employees"))).size());
        assertEquals(1, getJson(demo(get("/api/tips/periods"))).size());
        var tipSummaries = getJson(demo(get("/api/tips/periods/summary")));
        assertEquals(1, tipSummaries.size());
        var tipDetail = getJson(demo(get("/api/tips/periods/" + tipSummaries.get(0).get("id").asLong())));
        assertTrue(tipDetail.path("hours").isArray());
        assertEquals(tipSummaries.get(0).get("startDate"), tipDetail.get("startDate"));
        var demoUsers=getJson(demo(get("/api/admin/users")));
        assertEquals(4,demoUsers.size());
        assertTrue(java.util.stream.StreamSupport.stream(demoUsers.spliterator(),false).anyMatch(u->"equipo.demo@example.invalid".equals(u.path("email").asText())));
        for(var e:getJson(demo(get("/api/general/employees")))){
            assertTrue(e.hasNonNull("userId"));
            assertTrue(java.util.stream.StreamSupport.stream(demoUsers.spliterator(),false).anyMatch(u->u.path("id").asLong()==e.path("userId").asLong()&&!u.path("active").asBoolean()&&"EMPLOYEE".equals(u.path("role").asText())));
        }
        var today = LocalDate.now(ZoneId.of("Europe/Dublin"));
        var start = today.minusDays(31).toString();
        var end = today.plusDays(7).toString();
        var actualPlans = getJson(admin(get("/api/general/planned-shifts").param("startDate",start).param("endDate",end)));
        assertEquals(14, getJson(demo(get("/api/general/planned-shifts").param("startDate",start).param("endDate",end))).size());
        assertEquals(19, getJson(demo(get("/api/general/shifts").param("startDate",start).param("endDate",end))).size());
        assertEquals(2, getJson(demo(get("/api/general/labor-targets").param("startDate",start).param("endDate",end))).size());
        mvc.perform(demo(post("/api/products")).with(csrf()).contentType("application/json").content("""
          {"sku":"SANDBOX-EDIT","name":"Edited in demo","category":"Test","unit":"bottle","minimumStock":0,"sellingPrice":1,"active":true}
          """)).andExpect(status().isCreated());

        mvc.perform(admin(delete(CONTROL)).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.generated").value(false));
        for (var path : new String[]{"/api/products","/api/suppliers","/api/invoices","/api/recipes","/api/locations",
                "/api/sales-reports","/api/general/employees","/api/tips/periods","/api/tips/periods/summary","/api/admin/users"}) {
            assertEquals(0, getJson(demo(get(path))).size(), path);
        }
        assertEquals(real, getJson(admin(get("/api/products"))));
        assertEquals(realInventory, getJson(admin(get("/api/invoices"))));
        assertEquals(realStats, getJson(admin(get("/api/dashboard"))));
        assertEquals(realUsers, getJson(admin(get("/api/admin/users"))));
        assertEquals(realEmployees, getJson(admin(get("/api/general/employees"))));
        assertEquals(realLocations,getJson(admin(get("/api/locations"))));
        assertEquals(0, getJson(demo(get("/api/general/planned-shifts").param("startDate",start).param("endDate",end))).size());
        assertEquals(actualPlans, getJson(admin(get("/api/general/planned-shifts").param("startDate",start).param("endDate",end))));
        mvc.perform(admin(post(CONTROL)).with(csrf())).andExpect(status().isOk());
        mvc.perform(admin(delete(CONTROL)).with(csrf())).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.with(user("admin").roles("ADMIN"));
    }
    private MockHttpServletRequestBuilder demo(MockHttpServletRequestBuilder request) {
        return admin(request.header("X-BarStock-Workspace","demo"));
    }
    private JsonNode getJson(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }
}
