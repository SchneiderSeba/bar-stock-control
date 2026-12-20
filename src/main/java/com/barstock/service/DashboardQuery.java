package com.barstock.service;

import com.barstock.model.Product;
import com.barstock.model.SalesReport;
import com.barstock.model.SupplierInvoice;
import com.barstock.repository.InvoiceRepository;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.SalesReportRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class DashboardQuery {
    private static final Logger LOG = LoggerFactory.getLogger(DashboardQuery.class);
    private final ProductRepository products;
    private final InvoiceRepository invoices;
    private final SalesReportRepository salesReports;
    private final BusinessCalendar calendar;
    private final ObjectReader reportLines;

    public DashboardQuery(ProductRepository products, InvoiceRepository invoices, SalesReportRepository salesReports,
                          BusinessCalendar calendar, ObjectMapper json) {
        this.products = products;
        this.invoices = invoices;
        this.salesReports = salesReports;
        this.calendar = calendar;
        this.reportLines = json.reader()
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Transactional(readOnly = true)
    public Dashboard read() {
        List<Product> catalog = products.findAll();
        List<SupplierInvoice> allInvoices = invoices.findAll();
        BigDecimal stockValue = catalog.stream()
                .map(p -> p.getPricedQuantity().multiply(p.getCostPrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal revenue = catalog.stream()
                .map(p -> p.getPricedQuantity().multiply(p.getSellingPrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
        long lowStock = catalog.stream().filter(p -> p.getStock().compareTo(p.getMinimumStock()) <= 0).count();
        BigDecimal purchases = allInvoices.stream().map(SupplierInvoice::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);

        LocalDate today = calendar.today();
        LocalDate month = today.withDayOfMonth(1);
        LocalDate week = calendar.weekStart(today);
        DateRange previousMonth = new DateRange(month.minusMonths(1), month.minusDays(1));
        DateRange currentMonth = new DateRange(month, month.plusMonths(1).minusDays(1));
        DateRange previousWeek = new DateRange(week.minusWeeks(1), week.minusDays(1));
        DateRange currentWeek = new DateRange(week, week.plusDays(6));
        DateRange previousDay = new DateRange(today.minusDays(1), today.minusDays(1));
        DateRange currentDay = new DateRange(today, today);
        LocalDate first = previousMonth.start().isBefore(previousWeek.start()) ? previousMonth.start() : previousWeek.start();
        LocalDate last = currentMonth.end().isAfter(currentWeek.end()) ? currentMonth.end() : currentWeek.end();
        DateRange overall = new DateRange(first, last);
        List<ReportSubtotal> reports = salesReports.findAllByStatus(SalesReport.Status.APPLIED).stream()
                .filter(report -> overall.overlaps(report.startDate, report.endDate))
                .map(this::readReport).toList();

        MonthMetrics prior = period(previousMonth, allInvoices, reports);
        MonthMetrics current = period(currentMonth, allInvoices, reports);
        Map<DashboardPeriod, PeriodComparison> comparisons = new EnumMap<>(DashboardPeriod.class);
        comparisons.put(DashboardPeriod.DAY, compare(previousDay, currentDay, allInvoices, reports));
        comparisons.put(DashboardPeriod.WEEK, compare(previousWeek, currentWeek, allInvoices, reports));
        comparisons.put(DashboardPeriod.MONTH, new PeriodComparison(prior, current));
        return new Dashboard(stockValue, revenue, revenue.subtract(stockValue), purchases, catalog.size(), lowStock,
                new MonthlyComparison(prior, current), comparisons);
    }

    private ReportSubtotal readReport(SalesReport report) {
        BigDecimal total;
        try {
            total = subtotal(report.linesJson);
        } catch (IllegalArgumentException | JsonProcessingException invalid) {
            // Do not log the uploaded contents or parser exception fields.
            LOG.warn("Excluding sales report {} from dashboard: invalid lines or missing price snapshot", report.id);
            total = null;
        }
        return new ReportSubtotal(report.startDate, report.endDate, total);
    }

    private BigDecimal subtotal(String lines) throws JsonProcessingException {
        JsonNode rows = reportLines.readTree(lines);
        if (!rows.isArray()) {
            throw new IllegalArgumentException("Expected an array of consumption lines");
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode line : rows) {
            JsonNode quantity = line.path("stockDecrease");
            if (!quantity.isNumber() || quantity.decimalValue().signum() < 0) {
                throw new IllegalArgumentException("Every line needs a nonnegative quantity");
            }
            BigDecimal consumed = quantity.decimalValue();
            if (consumed.signum() == 0) {
                continue; // An explicit zero or an empty array is a valid no-movement report.
            }
            JsonNode price = line.path("revenuePricePerStockUnit");
            if (!price.isNumber() || price.decimalValue().signum() < 0) {
                throw new IllegalArgumentException("Positive consumption needs a nonnegative captured price");
            }
            // Legacy rows without captured prices are excluded, never valued with today's prices or zero.
            sum = sum.add(consumed.multiply(price.decimalValue()));
        }
        return sum;
    }

    private PeriodComparison compare(DateRange previous, DateRange current,
                                     List<SupplierInvoice> allInvoices, List<ReportSubtotal> reports) {
        return new PeriodComparison(period(previous, allInvoices, reports), period(current, allInvoices, reports));
    }

    private MonthMetrics period(DateRange range, List<SupplierInvoice> allInvoices, List<ReportSubtotal> reports) {
        BigDecimal sales = BigDecimal.ZERO;
        int accepted = 0;
        int excluded = 0;
        for (ReportSubtotal report : reports) {
            if (!range.overlaps(report.start(), report.end())) {
                continue;
            }
            if (report.value() == null) {
                excluded++;
                continue;
            }
            LocalDate overlapStart = report.start().isAfter(range.start()) ? report.start() : range.start();
            LocalDate overlapEnd = report.end().isBefore(range.end()) ? report.end() : range.end();
            long reportDays = ChronoUnit.DAYS.between(report.start(), report.end()) + 1;
            long overlapDays = ChronoUnit.DAYS.between(overlapStart, overlapEnd) + 1;
            BigDecimal ratio = BigDecimal.valueOf(overlapDays).divide(BigDecimal.valueOf(reportDays), MathContext.DECIMAL64);
            sales = sales.add(report.value().multiply(ratio));
            accepted++;
        }
        BigDecimal purchases = allInvoices.stream()
                .filter(invoice -> range.overlaps(invoice.getInvoiceDate(), invoice.getInvoiceDate()))
                .map(SupplierInvoice::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        sales = sales.setScale(2, RoundingMode.HALF_UP);
        purchases = purchases.setScale(2, RoundingMode.HALF_UP);
        return new MonthMetrics(range.start(), range.end(), sales, purchases, sales.subtract(purchases), accepted, excluded);
    }

    private record DateRange(LocalDate start, LocalDate end) {
        boolean overlaps(LocalDate first, LocalDate last) {
            return !first.isAfter(last) && !first.isAfter(end) && !last.isBefore(start);
        }
    }

    private record ReportSubtotal(LocalDate start, LocalDate end, BigDecimal value) {}
    public record MonthMetrics(LocalDate startDate, LocalDate endDate, BigDecimal sales, BigDecimal purchases,
                               BigDecimal profit, int appliedReportCount, int excludedSalesReportCount) {}
    public record MonthlyComparison(MonthMetrics previous, MonthMetrics current) {}
    public enum DashboardPeriod { DAY, WEEK, MONTH }
    public record PeriodComparison(MonthMetrics previous, MonthMetrics current) {}
    public record Dashboard(BigDecimal stockValue, BigDecimal potentialRevenue, BigDecimal potentialProfit, BigDecimal purchases,
                            long productCount, long lowStockCount, MonthlyComparison monthlyComparison,
                            Map<DashboardPeriod, PeriodComparison> comparisons) {}
}
