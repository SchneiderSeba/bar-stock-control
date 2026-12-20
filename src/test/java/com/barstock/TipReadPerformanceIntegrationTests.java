package com.barstock;

import com.barstock.model.TipDay;
import com.barstock.model.TipEmployee;
import com.barstock.model.TipHours;
import com.barstock.model.TipPeriod;
import com.barstock.repository.TipDayRepository;
import com.barstock.repository.TipEmployeeRepository;
import com.barstock.repository.TipHoursRepository;
import com.barstock.repository.TipPeriodRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=${BARSTOCK_TIP_TEST_JDBC:jdbc:h2:mem:barstock-tip-reads;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@AutoConfigureMockMvc
@WithMockUser
class TipReadPerformanceIntegrationTests {
    private static final String EMPLOYEES = "/api/tips/employees";
    private static final String PERIODS = "/api/tips/periods";
    private static final String SUMMARIES = PERIODS + "/summary";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManagerFactory emf;
    @Autowired TipPeriodRepository periods;
    @Autowired TipEmployeeRepository employees;
    @Autowired TipDayRepository days;
    @Autowired TipHoursRepository hours;

    @Test
    void editorReadsOnlyHeadersAndOneDetailWithOneOrTwentySixPeriods() throws Exception {
        var people = new ArrayList<TipEmployee>();
        for (int i = 0; i < 5; i++) {
            var employee = new TipEmployee();
            employee.setName("Test tips " + i);
            employee.setTeam(i < 4 ? TipEmployee.Team.FLOOR : TipEmployee.Team.KITCHEN);
            people.add(employee);
        }
        people = new ArrayList<>(employees.saveAll(people));
        LocalDate start = LocalDate.of(2034, 1, 2);
        var selected = seed(start, people);
        var one = measure(1, selected.getId());
        for (int i = 1; i < 26; i++) seed(start.minusWeeks(2L * i), people);
        var many = measure(26, selected.getId());
        assertEquals(one.statements(), many.statements(), "Selected detail does not depend on history size");
        mvc.perform(get(PERIODS + "/99999999")).andExpect(status().isNotFound());
    }

    private record Measure(long statements, long bytes) {}

    private Measure measure(int count, long selected) throws Exception {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        byte[] history = body(SUMMARIES);
        assertEquals(1, stats.getPrepareStatementCount(), "Header projection is one SQL query");
        JsonNode rows = json.readTree(history);
        assertEquals(count, rows.size());
        for (JsonNode row : rows) {
            assertEquals(3, row.size()); // No amounts, snapshots, employees or payouts.
            assertTrue(row.hasNonNull("id") && row.hasNonNull("startDate") && row.hasNonNull("status"));
        }
        assertEquals(selected, rows.get(0).path("id").asLong());
        stats.clear();
        byte[] people = body(EMPLOYEES);
        byte[] detail = body(PERIODS + "/" + selected);
        assertEquals(70, json.readTree(detail).path("hours").size());
        var current = new Measure(1 + stats.getPrepareStatementCount(), history.length + people.length + detail.length);
        stats.clear();
        byte[] previousRead = body(PERIODS);
        assertEquals(json.readTree(previousRead).get(0), json.readTree(detail));
        var old = new Measure(1 + stats.getPrepareStatementCount(), people.length + previousRead.length);
        if (count > 1) {
            assertTrue(old.statements() > current.statements());
            assertTrue(old.bytes() > current.bytes());
        }
        // Old post-save refresh transferred the same people/document payload as initial load without the selected-detail call.
        System.out.printf("Tips %d periods: initial legacy %d SQL/%d bytes, lazy %d SQL/%d bytes; post-save legacy GET %d SQL/%d bytes, local 0/0 (same PUT response)%n",
                count, old.statements(), old.bytes(), current.statements(), current.bytes(), old.statements(), old.bytes());
        return current;
    }

    private byte[] body(String path) throws Exception {
        return mvc.perform(get(path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    private TipPeriod seed(LocalDate start, List<TipEmployee> people) {
        TipPeriod period = new TipPeriod();
        period.setStartDate(start);
        period = periods.save(period);
        var cashEntries = new ArrayList<TipDay>();
        var hourEntries = new ArrayList<TipHours>();
        for (int offset = 0; offset < 14; offset++) {
            var cash = new TipDay();
            cash.setPeriod(period);
            cash.setDay(start.plusDays(offset));
            cash.setCash(BigDecimal.valueOf(40));
            cashEntries.add(cash);
            for (TipEmployee person : people) {
                var value = new TipHours();
                value.setPeriod(period);
                value.setEmployee(person);
                value.setDay(cash.getDay());
                value.setHours(BigDecimal.valueOf(7));
                hourEntries.add(value);
            }
        }
        days.saveAll(cashEntries);
        hours.saveAll(hourEntries);
        return period;
    }
}
