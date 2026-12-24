package com.barstock.api;

import com.barstock.api.InventoryViews.*;
import com.barstock.model.Product;
import com.barstock.model.SupplierInvoice;
import java.time.LocalDate;
import com.barstock.repository.InventoryReadRepository;
import com.barstock.repository.InvoiceRepository;
import com.barstock.repository.ProductRepository;
import java.util.Comparator;
import java.util.Locale;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class InventoryReadController {
    private static final int PAGE_SIZE = 25;
    private final InventoryReadRepository reads;
    private final ProductRepository products;
    private final InvoiceRepository invoices;

    public InventoryReadController(InventoryReadRepository reads, ProductRepository products, InvoiceRepository invoices) {
        this.reads = reads;
        this.products = products;
        this.invoices = invoices;
    }

    @GetMapping("/products/page")
    public Page<ProductSummary> products(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "") String q) {
        return Page.from(reads.productPage(q.trim().toLowerCase(Locale.ROOT), pagination(page)));
    }

    @GetMapping("/products/summary")
    public List<ProductSummary> productSummary() { return reads.productAll(); }

    @GetMapping("/products/{id}")
    @Transactional(readOnly = true)
    public Product product(@PathVariable Long id) {
        return products.findById(id).orElseThrow(() -> notFound("Product"));
    }

    @GetMapping("/products/{id}/purchases")
    public List<Purchase> purchases(@PathVariable Long id) {
        if (!products.existsById(id)) throw notFound("Product");
        return reads.productPurchases(id);
    }

    @GetMapping("/invoices/page")
    public Page<InvoiceHeader> invoices(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "0") long supplierId,
                                         @RequestParam(required = false) SupplierInvoice.Status status,
                                         @RequestParam(defaultValue = "") String q,
                                         @RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to) {
        LocalDate start = from == null ? LocalDate.of(1, 1, 1) : from;
        LocalDate end = to == null ? LocalDate.of(9999, 12, 31) : to;
        if (supplierId < 0 || q.length() > 255 || start.isAfter(end))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtros de factura inválidos");
        return Page.from(reads.invoicePage(supplierId, status == null, status == null ? SupplierInvoice.Status.PENDING : status,
                q.trim().toLowerCase(Locale.ROOT), start, end, pagination(page)));
    }

    @GetMapping("/invoices/{id}/lines")
    public List<InvoiceLine> invoiceLines(@PathVariable Long id) {
        if (!invoices.existsById(id)) throw notFound("Invoice");
        return reads.invoiceLines(id);
    }

    @GetMapping("/suppliers/{id}/invoice-products")
    @Transactional(readOnly = true)
    public List<InvoiceOption> invoiceProducts(@PathVariable Long id) {
        return Stream.concat(reads.invoiceOptions(id).stream(), reads.legacyInvoiceOptions(id).stream())
            .sorted(Comparator.comparing(InvoiceOption::name).thenComparing(InvoiceOption::productId))
            .toList();
    }

    private static PageRequest pagination(int page) {
        if (page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Página inválida");
        return PageRequest.of(page, PAGE_SIZE);
    }

    private static ResponseStatusException notFound(String type) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, type + " not found");
    }
}
