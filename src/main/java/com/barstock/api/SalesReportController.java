package com.barstock.api;

import com.barstock.model.SalesReport;
import com.barstock.repository.SalesReportRepository;
import com.barstock.service.sales.ReportView;
import com.barstock.service.sales.SalesReportApplication;
import com.barstock.service.sales.SalesReportImport;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/sales-reports")
public class SalesReportController {
    private final SalesReportRepository reports;
    private final ReportView.Codec codec;
    private final SalesReportImport importer;
    private final SalesReportApplication application;

    public SalesReportController(SalesReportRepository reports, ReportView.Codec codec, SalesReportImport importer,
                                 SalesReportApplication application) {
        this.reports = reports;
        this.codec = codec;
        this.importer = importer;
        this.application = application;
    }

    @GetMapping
    public List<ReportView> list() {
        return reports.findAllByOrderByUploadedAtDescIdDesc().stream().map(codec::view).toList();
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id) {
        SalesReport report = reports.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reporte inexistente"));
        return ResponseEntity.ok()
            .header("Content-Type", report.format == SalesReport.Format.PRODUCT_MIX ? "application/zip" : "text/csv; charset=UTF-8")
            .header("Content-Disposition", ContentDisposition.attachment().filename(report.fileName, StandardCharsets.UTF_8).build().toString())
            .header("Cache-Control", "private, no-store").body(report.csvData);
    }

    @PostMapping(consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportView upload(@RequestParam MultipartFile file, @RequestParam SalesReport.Period period,
                             @RequestParam LocalDate startDate, @RequestParam(required = false) String recipeLinks) throws IOException {
        return importer.uploadCsv(bytes(file, "CSV"), filename(file, "ventas.csv"), period, startDate, recipeLinks);
    }

    @PostMapping(value = "/csv/preview", consumes = "multipart/form-data")
    public SalesReportImport.CsvPreview previewCsv(@RequestParam MultipartFile file) throws IOException {
        return importer.previewCsv(bytes(file, "CSV"));
    }

    @PostMapping(value = "/product-mix/preview", consumes = "multipart/form-data")
    public SalesReportImport.MixPreview previewProductMix(@RequestParam MultipartFile file) throws IOException {
        return importer.previewMix(bytes(file, "ZIP ProductMix"));
    }

    @PostMapping(value = "/product-mix", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportView uploadProductMix(@RequestParam MultipartFile file, @RequestParam SalesReport.Period period,
                                       @RequestParam LocalDate startDate, @RequestParam String mappings) throws IOException {
        return importer.uploadMix(bytes(file, "ZIP ProductMix"), filename(file, "ProductMix.zip"), period, startDate, mappings);
    }

    @PostMapping("/{id}/apply")
    public ReportView apply(@PathVariable Long id) {
        return application.apply(id);
    }

    private static byte[] bytes(MultipartFile file, String kind) throws IOException {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un " + kind + " de hasta 2 MB");
        return file.getBytes();
    }

    private static String filename(MultipartFile file, String fallback) {
        return Optional.ofNullable(file.getOriginalFilename()).orElse(fallback);
    }
}
