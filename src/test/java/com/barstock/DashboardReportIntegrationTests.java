package com.barstock;

import com.barstock.model.SalesReport;
import com.barstock.repository.SalesReportRepository;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
class DashboardReportIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SalesReportRepository reports;
    @Autowired BusinessCalendar calendar;

    @Test void dashboardCountsOnlyCompleteReportsAndExposesExclusionsByPeriod() throws Exception {
        JsonNode before = dashboardDay();
        LocalDate today = calendar.today();
        List<Long> inserted = new ArrayList<>();
        try {
            inserted.add(saveReport(today, today.plusDays(1), """
                    [{"productId":1,"stockDecrease":2.5,"revenuePricePerStockUnit":4},
                     {"productId":2,"stockDecrease":1,"revenuePricePerStockUnit":0}]
                    """));
            inserted.add(saveReport(today, today, "[]"));
            inserted.add(saveReport(today, today, """
                    [{"productId":1,"stockDecrease":0}]
                    """));
            // Valid prefix must not leak into totals when a later row has no historical price.
            inserted.add(saveReport(today, today, """
                    [{"productId":1,"stockDecrease":1,"revenuePricePerStockUnit":100},
                     {"productId":2,"stockDecrease":1}]
                    """));
            inserted.add(saveReport(today, today, "[broken"));
            inserted.add(saveReport(today, today, """
                    [{"productId":1,"stockDecrease":"9","revenuePricePerStockUnit":3}]
                    """));
            inserted.add(saveReport(today.minusMonths(5), today.minusMonths(5), "[broken"));

            JsonNode after = dashboardDay();
            assertEquals(0, after.path("sales").decimalValue().compareTo(before.path("sales").decimalValue().add(new BigDecimal("5.00"))));
            assertEquals(before.path("appliedReportCount").asInt() + 3, after.path("appliedReportCount").asInt());
            assertEquals(before.path("excludedSalesReportCount").asInt() + 3, after.path("excludedSalesReportCount").asInt());
        } finally {
            reports.deleteAllById(inserted);
        }
    }

    private long saveReport(LocalDate start, LocalDate end, String lines) {
        SalesReport report = new SalesReport();
        report.fileName = "synthetic.csv";
        report.importKey = UUID.randomUUID().toString();
        report.startDate = start;
        report.endDate = end;
        report.period = SalesReport.Period.DAILY;
        report.status = SalesReport.Status.APPLIED;
        report.linesJson = lines;
        return reports.save(report).id;
    }

    private JsonNode dashboardDay() throws Exception {
        String payload = mvc.perform(get("/api/dashboard")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(payload).path("comparisons").path("DAY").path("current");
    }
}
