package com.barstock;

import com.barstock.model.AppUser;
import com.barstock.repository.UserRepository;
import com.barstock.repository.TipEmployeeRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=${BARSTOCK_TEST_JDBC:jdbc:h2:mem:employee-access;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}")
@AutoConfigureMockMvc
class EmployeeAccountIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired TipEmployeeRepository employees;
    @Autowired PasswordEncoder passwords;
    @Test void newEmployeeHasDisabledIdentityAndOwnProfileOnlyAfterInitialPasswordChange() throws Exception {
        var location=json.readTree(mvc.perform(post("/api/locations").with(user("admin").roles("ADMIN")).with(csrf())
          .contentType("application/json").content("{\"name\":\"Synthetic location\",\"address\":\"Synthetic address\"}"))
          .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        var e=json.readTree(mvc.perform(post("/api/general/employees").with(user("admin").roles("ADMIN")).with(csrf())
          .contentType("application/json").content("""
          {"name":"Synthetic cook","sector":"KITCHEN","team":"KITCHEN","position":"Commi Chef","hourlyCost":19,"active":true,"homeLocationId":%d}
          """.formatted(location.path("id").asLong())))
          .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").isNumber()).andReturn().getResponse().getContentAsString());
        AppUser u=users.findById(e.path("userId").asLong()).orElseThrow();
        assertEquals("EMPLOYEE",u.getRole());assertFalse(u.isActive());assertTrue(u.getMustChangePassword());assertFalse(u.getEmail().contains("@"));
        assertTrue(u.getPasswordHash().startsWith("{unusable}"));
        mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content(login(u.getEmail(),"SyntheticTemp12345"))).andExpect(status().isUnauthorized());
        // Activation is fixture-only in standalone mode; HTTP tenant tests cover the supervised admin workflow.
        u.setEmail("synthetic-cook");u.setPasswordHash(passwords.encode("SyntheticTemp12345"));u.setActive(true);users.saveAndFlush(u);
        var result=mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content(login(u.getEmail(),"SyntheticTemp12345")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EMPLOYEE")).andExpect(jsonPath("$.mustChangePassword").value(true)).andReturn();
        MockHttpSession session=(MockHttpSession)result.getRequest().getSession(false);
        mvc.perform(get("/api/employee/me").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/password").session(session).with(csrf()).contentType("application/json")
          .content("{\"currentPassword\":\"SyntheticTemp12345\",\"newPassword\":\"SyntheticFinal12345\"}"))
          .andExpect(status().isOk());
        mvc.perform(get("/api/employee/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Synthetic cook"))
          .andExpect(jsonPath("$.location").value("Synthetic location")).andExpect(jsonPath("$.hourlyCost").doesNotExist()).andExpect(jsonPath("$.email").doesNotExist());
        for(String path : new String[]{"/api/general/employees","/api/general/managers-notes/locations","/api/tips/periods","/api/suppliers","/api/products","/api/dashboard","/api/admin/users","/api/locations","/api/master/companies","/api/future-unlisted"})
            mvc.perform(get(path).session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/general/employees").session(session).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        u=users.findById(u.getId()).orElseThrow();u.setActive(false);u.setSessionVersion(u.getSessionVersion()+1);users.saveAndFlush(u);
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }
    private String login(String login,String password)throws Exception{return json.writeValueAsString(java.util.Map.of("email",login,"password",password));}
}
