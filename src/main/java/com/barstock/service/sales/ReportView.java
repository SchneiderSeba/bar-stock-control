package com.barstock.service.sales;

import com.barstock.model.SalesReport;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ReportView(Long id, String fileName, SalesReport.Format format, SalesReport.Period period,
                         LocalDate startDate, LocalDate endDate, SalesReport.Status status, Instant uploadedAt,
                         Instant appliedAt, int rowCount, int productCount, List<StockConsumption.Line> lines,
                         List<String> errors) {
    @Component
    public static final class Codec {
        private final ObjectMapper json;

        Codec(ObjectMapper json) { this.json = json; }

        public ReportView view(SalesReport report) {
            try {
                List<StockConsumption.Line> lines = json.readValue(report.linesJson, new TypeReference<>() {});
                // Handle pending direct CSV reports created before sold bottle units became the source of truth.
                if (report.status == SalesReport.Status.READY && (report.format == null || report.format == SalesReport.Format.CSV)) {
                    lines = lines.stream().map(line -> "bottle".equalsIgnoreCase(line.stockUnit())
                        ? line.withDecrease(StockConsumption.quantity(line.sold()), 1)
                        : line).toList();
                }
                return view(report, lines, json.readValue(report.errorsJson, new TypeReference<>() {}));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Reporte guardado inválido", e);
            }
        }

        ReportView view(SalesReport report, List<StockConsumption.Line> lines, List<String> errors) {
            return new ReportView(report.id, report.fileName, report.format == null ? SalesReport.Format.CSV : report.format,
                report.period, report.startDate, report.endDate, report.status, report.uploadedAt, report.appliedAt,
                report.rowCount, report.productCount, lines, errors);
        }

        public void saveLines(SalesReport report, List<StockConsumption.Line> lines) {
            try {
                report.linesJson = json.writeValueAsString(lines);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("No se pudieron guardar las líneas de venta", e);
            }
        }
    }
}
