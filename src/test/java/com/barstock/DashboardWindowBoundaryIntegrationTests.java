package com.barstock;

import com.barstock.model.SalesReport;
import com.barstock.model.Supplier;
import com.barstock.model.SupplierInvoice;
import com.barstock.repository.InvoiceRepository;
import com.barstock.repository.SalesReportRepository;
import com.barstock.repository.SupplierRepository;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DashboardWindowBoundaryIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SalesReportRepository reports;
    @Autowired InvoiceRepository invoices;
    @Autowired SupplierRepository suppliers;
    @Autowired BusinessCalendar calendar;

    @TestConfiguration
    static class FixedDublinCalendar {
        @Bean @Primary Clock fixedDashboardClock() {
            return Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Test void januaryFirstKeepsCrossYearProrationAndPurchasesAcrossAllSixWindows() throws Exception {
        JsonNode before = dashboard();
        LocalDate today = calendar.today();
        assertEquals(LocalDate.of(2027, 1, 1), today);
        LocalDate yesterday = today.minusDays(1);
        LocalDate monday = calendar.weekStart(today);

        Long splitReport = saveReport(yesterday, today.plusDays(1), SalesReport.Status.APPLIED, lines("360"));
        Long previousWeek = saveReport(monday.minusDays(1), monday.minusDays(1), SalesReport.Status.APPLIED, lines("20"));
        Long invalidInWindow = saveReport(today, today, SalesReport.Status.APPLIED, "[{}]");
        Long old = saveReport(today.minusMonths(3), today.minusMonths(3), SalesReport.Status.APPLIED, "[{}]");
        Long pending = saveReport(today, today, SalesReport.Status.READY, lines("999"));
        Set<Long> fixtures = Set.of(splitReport, previousWeek, invalidInWindow, old, pending);
        Set<Long> selected = reports.findForDashboard(SalesReport.Status.APPLIED, today.minusMonths(1), today.plusMonths(1))
                .stream().map(SalesReportRepository.DashboardReport::getId).filter(fixtures::contains).collect(Collectors.toSet());
        assertEquals(Set.of(splitReport, previousWeek, invalidInWindow), selected);

        Supplier supplier = new Supplier();
        supplier.setName("Fixed-year dashboard test supplier");
        supplier = suppliers.save(supplier);
        saveInvoice(supplier, today.minusMonths(4), "11", SupplierInvoice.Status.PAID);
        saveInvoice(supplier, monday.minusDays(1), "7", SupplierInvoice.Status.OVERDUE);
        saveInvoice(supplier, yesterday, "3", SupplierInvoice.Status.PENDING);
        saveInvoice(supplier, yesterday, "2", SupplierInvoice.Status.PAID);
        saveInvoice(supplier, today, "17", SupplierInvoice.Status.PAID);
        saveInvoice(supplier, today.plusDays(2), "13", SupplierInvoice.Status.OVERDUE);

        JsonNode after = dashboard();
        amountDelta(before, after, "/purchases", "53");
        compare(before, after, "DAY/previous", "120", "5", 1, 0);
        compare(before, after, "DAY/current", "120", "17", 1, 1);
        compare(before, after, "WEEK/previous", "20", "7", 1, 0);
        compare(before, after, "WEEK/current", "360", "35", 1, 1);
        compare(before, after, "MONTH/previous", "140", "12", 2, 0);
        compare(before, after, "MONTH/current", "240", "30", 1, 1);
        assertEquals(after.at("/comparisons/MONTH/previous"), after.at("/monthlyComparison/previous"));
        assertEquals(after.at("/comparisons/MONTH/current"), after.at("/monthlyComparison/current"));
    }

    private void compare(JsonNode before, JsonNode after, String window, String sales, String purchases,
                         int accepted, int excluded) {
        String path = "/comparisons/" + window;
        amountDelta(before, after, path + "/sales", sales);
        amountDelta(before, after, path + "/purchases", purchases);
        amountDelta(before, after, path + "/profit", new BigDecimal(sales).subtract(new BigDecimal(purchases)).toPlainString());
        assertEquals(accepted, after.at(path + "/appliedReportCount").asInt() - before.at(path + "/appliedReportCount").asInt());
        assertEquals(excluded, after.at(path + "/excludedSalesReportCount").asInt() - before.at(path + "/excludedSalesReportCount").asInt());
    }

    private void amountDelta(JsonNode before, JsonNode after, String path, String expected) {
        BigDecimal delta = after.at(path).decimalValue().subtract(before.at(path).decimalValue());
        assertEquals(0, delta.compareTo(new BigDecimal(expected)), path + ": " + delta);
    }

    private JsonNode dashboard() throws Exception {
        return json.readTree(mvc.perform(get("/api/dashboard")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String lines(String price) {
        return "[{\"stockDecrease\":1,\"revenuePricePerStockUnit\":" + price + "}]";
    }

    private Long saveReport(LocalDate start, LocalDate end, SalesReport.Status status, String lines) {
        SalesReport report = new SalesReport();
        report.fileName = "synthetic dashboard fixture.csv";
        report.importKey = UUID.randomUUID().toString();
        report.startDate = start;
        report.endDate = end;
        report.status = status;
        report.period = SalesReport.Period.DAILY;
        report.linesJson = lines;
        return reports.save(report).id;
    }

    private void saveInvoice(Supplier supplier, LocalDate date, String amount, SupplierInvoice.Status status) {
        SupplierInvoice invoice = new SupplierInvoice();
        invoice.setInvoiceNumber(UUID.randomUUID().toString());
        invoice.setSupplier(supplier);
        invoice.setInvoiceDate(date);
        invoice.setStatus(status);
        invoice.setTotal(new BigDecimal(amount));
        invoices.save(invoice);
    }
}
