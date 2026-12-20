package com.barstock.service;

import com.barstock.api.InventoryViews.ProductSummary;
import com.barstock.model.SalesReport;
import com.barstock.repository.InvoiceRepository;
import com.barstock.repository.InventoryReadRepository;
import com.barstock.repository.SalesReportRepository;
import com.barstock.repository.SalesReportRepository.DashboardReport;
import com.barstock.repository.InvoiceRepository.DailyPurchases;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class DashboardQuery {
    private static final Logger LOG = LoggerFactory.getLogger(DashboardQuery.class);
    private final InventoryReadRepository products;
    private final InvoiceRepository invoices;
    private final SalesReportRepository salesReports;
    private final BusinessCalendar calendar;
    private final ObjectReader reportLines;

    public DashboardQuery(InventoryReadRepository products, InvoiceRepository invoices, SalesReportRepository salesReports,
                          BusinessCalendar calendar, ObjectMapper json) {
        this.products = products;
        this.invoices = invoices;
        this.salesReports = salesReports;
        this.calendar = calendar;
        this.reportLines = json.reader()
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard read() {
        List<ProductSummary> catalog = products.productAll();
        BigDecimal stockValue = catalog.stream()
                .map(p -> pricedQuantity(p).multiply(p.costPrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal revenue = catalog.stream()
                .map(p -> pricedQuantity(p).multiply(p.sellingPrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
        long lowStock = catalog.stream().filter(p -> p.stock().compareTo(p.minimumStock()) <= 0).count();
        BigDecimal purchases = Objects.requireNonNullElse(invoices.totalPurchases(), BigDecimal.ZERO);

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
        List<ReportSubtotal> reports = salesReports.findForDashboard(SalesReport.Status.APPLIED, overall.start(), overall.end())
                .stream().map(this::readReport).toList();
        List<DailyPurchases> dailyPurchases = invoices.dailyPurchasesBetween(overall.start(), overall.end());

        MonthMetrics prior = period(previousMonth, dailyPurchases, reports);
        MonthMetrics current = period(currentMonth, dailyPurchases, reports);
        Map<DashboardPeriod, PeriodComparison> comparisons = new EnumMap<>(DashboardPeriod.class);
        comparisons.put(DashboardPeriod.DAY, compare(previousDay, currentDay, dailyPurchases, reports));
        comparisons.put(DashboardPeriod.WEEK, compare(previousWeek, currentWeek, dailyPurchases, reports));
        comparisons.put(DashboardPeriod.MONTH, new PeriodComparison(prior, current));
        return new Dashboard(stockValue, revenue, revenue.subtract(stockValue), purchases, catalog.size(), lowStock,
                new MonthlyComparison(prior, current), comparisons);
    }

    private static BigDecimal pricedQuantity(ProductSummary product) {
        return "keg".equals(product.unit())
                ? product.stock().divide(BigDecimal.valueOf(product.kegSizeLitres()), MathContext.DECIMAL64)
                : product.stock();
    }

    private ReportSubtotal readReport(DashboardReport report) {
        BigDecimal total;
        try {
            total = subtotal(report.getLinesJson());
        } catch (IllegalArgumentException | JsonProcessingException invalid) {
            // Do not log the uploaded contents or parser exception fields.
            LOG.warn("Excluding sales report {} from dashboard: invalid lines or missing price snapshot", report.getId());
            total = null;
        }
        return new ReportSubtotal(report.getStartDate(), report.getEndDate(), total);
    }

    private BigDecimal subtotal(String lines) throws JsonProcessingException {
        if (lines == null) {
            throw new IllegalArgumentException("Expected stored consumption lines");
        }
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
                                     List<DailyPurchases> dailyPurchases, List<ReportSubtotal> reports) {
        return new PeriodComparison(period(previous, dailyPurchases, reports), period(current, dailyPurchases, reports));
    }

    private MonthMetrics period(DateRange range, List<DailyPurchases> dailyPurchases, List<ReportSubtotal> reports) {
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
        BigDecimal purchases = dailyPurchases.stream()
                .filter(day -> range.overlaps(day.getDate(), day.getDate()))
                .map(DailyPurchases::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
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
