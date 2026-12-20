package com.barstock;

import com.barstock.repository.TipPeriodRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class TipPeriodConcurrencyIntegrationTests {
    private static final String PERIODS = "/api/tips/periods";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TipPeriodRepository periods;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void competingOverlappingDatesCommitOnlyOnePeriodInEachWorkspace() throws Exception {
        LocalDate firstMonday = LocalDate.parse("2040-01-02");
        // Use the same dates in the two schemas; live records must not block demo or vice versa.
        for (boolean demo : new boolean[]{true, false}) {
            var racing = new CyclicBarrier(2);
            var workers = Executors.newFixedThreadPool(2);
            try {
                Callable<MvcResult> first = () -> {
                    racing.await(10, TimeUnit.SECONDS);
                    return mvc.perform(create(firstMonday, demo)).andReturn();
                };
                Callable<MvcResult> second = () -> {
                    racing.await(10, TimeUnit.SECONDS);
                    return mvc.perform(create(firstMonday.plusWeeks(1), demo)).andReturn();
                };
                var a = workers.submit(first);
                var b = workers.submit(second);
                MvcResult aResult = a.get(15, TimeUnit.SECONDS);
                MvcResult bResult = b.get(15, TimeUnit.SECONDS);
                var statuses = new ArrayList<>(List.of(code(aResult), code(bResult)));
                statuses.sort(Integer::compareTo);
                assertEquals(List.of(201, 400), statuses);
                assertTrue((code(aResult) == 400 ? aResult : bResult).getResponse().getErrorMessage().contains("superpone"));
                LocalDate winner = LocalDate.parse(body(code(aResult) == 201 ? aResult : bResult).path("startDate").asText());
                mvc.perform(create(winner.plusWeeks(2), demo)).andExpect(status().isCreated());

                JsonNode list = body(mvc.perform(workspace(get(PERIODS + "/summary"), demo))
                        .andExpect(status().isOk()).andReturn());
                var range = new ArrayList<LocalDate>();
                for (JsonNode p : list) {
                    var date = LocalDate.parse(p.path("startDate").asText());
                    if (!date.isBefore(firstMonday) && !date.isAfter(firstMonday.plusWeeks(3))) range.add(date);
                }
                assertEquals(List.of(winner.plusWeeks(2), winner), range);
            } finally {
                workers.shutdownNow();
            }
        }
    }

    @Test
    void concurrentEditThatCommitsFirstIsIncludedInConfirmedSnapshot() throws Exception {
        var day = LocalDate.parse("2041-01-07");
        var period = seedPeriod(day);
        String path = PERIODS + "/" + period;
        var responses = raceWithFirstWriteHoldingRow(period, cash(path, day, 45), confirm(path));
        assertEquals(200, code(responses.get(0)));
        assertEquals(200, code(responses.get(1)));
        assertConfirmed(path, 45);
    }

    @Test
    void concurrentEditBehindAConfirmationCannotChangeConfirmedSnapshot() throws Exception {
        var day = LocalDate.parse("2041-01-21");
        var period = seedPeriod(day);
        String path = PERIODS + "/" + period;
        var responses = raceWithFirstWriteHoldingRow(period, confirm(path), cash(path, day, 45));
        assertEquals(200, code(responses.get(0)));
        assertEquals(400, code(responses.get(1)));
        assertTrue(responses.get(1).getResponse().getErrorMessage().contains("confirmado"));
        assertConfirmed(path, 25);
    }

    private List<MvcResult> raceWithFirstWriteHoldingRow(long id, RequestBuilder first, RequestBuilder second) throws Exception {
        var locked = new CountDownLatch(1);
        var continueFirst = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            // Hold the real database row on one connection before issuing both simulated HTTP requests.
            // The first HTTP request joins that transaction; the second runs on a separate connection.
            var a = workers.submit(() -> new TransactionTemplate(transactions).execute(transaction -> {
                periods.findLockedById(id).orElseThrow();
                locked.countDown();
                try {
                    if (!continueFirst.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Race did not start");
                    return mvc.perform(first).andReturn();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(locked.await(10, TimeUnit.SECONDS));
            var b = workers.submit(() -> mvc.perform(second).andReturn());
            assertThrows(TimeoutException.class, () -> b.get(250, TimeUnit.MILLISECONDS));
            continueFirst.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            continueFirst.countDown();
            workers.shutdownNow();
        }
    }

    private void assertConfirmed(String path, int amount) throws Exception {
        mvc.perform(workspace(get(path), false)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"))
            .andExpect(jsonPath("$.days[0].cash").value(amount))
            .andExpect(jsonPath("$.week1.cash").value(amount))
            .andExpect(jsonPath("$.week1.rounded").value(amount))
            .andExpect(jsonPath("$.reconstructed").value(false));
    }

    private long seedPeriod(LocalDate day) throws Exception {
        long id = body(mvc.perform(create(day, false)).andExpect(status().isCreated()).andReturn()).path("id").asLong();
        String path = PERIODS + "/" + id;
        for (String team : List.of("FLOOR", "KITCHEN")) {
            long employee = body(mvc.perform(workspace(post("/api/tips/employees"), false).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                            "name", team + " concurrency " + day, "team", team, "active", true))))
                    .andExpect(status().isCreated()).andReturn()).path("id").asLong();
            mvc.perform(workspace(put(path + "/hours"), false).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("employeeId", employee, "day", day.toString(), "hours", 5))))
                    .andExpect(status().isOk());
        }
        mvc.perform(cash(path, day, 25)).andExpect(status().isOk());
        return id;
    }

    private MockHttpServletRequestBuilder create(LocalDate date, boolean demo) throws Exception {
        return workspace(post(PERIODS), demo).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("startDate", date.toString())));
    }

    private MockHttpServletRequestBuilder cash(String path, LocalDate day, int amount) throws Exception {
        return workspace(put(path + "/days"), false).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("day", day.toString(), "cash", amount)));
    }

    private MockHttpServletRequestBuilder confirm(String path) {
        return workspace(post(path + "/confirm"), false).with(csrf());
    }

    private MockHttpServletRequestBuilder workspace(MockHttpServletRequestBuilder request, boolean demo) {
        request.with(user("concurrency").roles("ADMIN"));
        if (demo) request.header("X-BarStock-Workspace", "demo");
        return request;
    }

    private static int code(MvcResult result) { return result.getResponse().getStatus(); }

    private JsonNode body(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }
}
