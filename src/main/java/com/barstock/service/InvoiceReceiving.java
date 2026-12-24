package com.barstock.service;

import com.barstock.api.ApiController.InvoiceInput;
import com.barstock.api.ApiController.InvoiceLineInput;
import com.barstock.api.ApiController.NewInvoiceProductInput;
import com.barstock.api.ApiController.ProductInput;
import com.barstock.api.ApiController.SupplierSkuInput;
import com.barstock.model.Product;
import com.barstock.model.ProductSupplierSku;
import com.barstock.model.StockMovement;
import com.barstock.model.Supplier;
import com.barstock.model.SupplierInvoice;
import com.barstock.model.SupplierInvoiceItem;
import com.barstock.repository.InvoiceRepository;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.ProductSupplierSkuRepository;
import com.barstock.repository.StockMovementRepository;
import com.barstock.repository.SupplierRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Service
public class InvoiceReceiving {
    private final ProductRepository products;
    private final SupplierRepository suppliers;
    private final InvoiceRepository invoices;
    private final StockMovementRepository movements;
    private final ProductSupplierSkuRepository supplierSkus;
    private final ProductCatalog catalog;
    private final BusinessCalendar calendar;

    public InvoiceReceiving(ProductRepository products, SupplierRepository suppliers, InvoiceRepository invoices,
                            StockMovementRepository movements, ProductSupplierSkuRepository supplierSkus,
                            ProductCatalog catalog, BusinessCalendar calendar) {
        this.products = products;
        this.suppliers = suppliers;
        this.invoices = invoices;
        this.movements = movements;
        this.supplierSkus = supplierSkus;
        this.catalog = catalog;
        this.calendar = calendar;
    }

    @Transactional
    public SupplierInvoice receive(InvoiceInput input) {
        String invoiceNumber = input.invoiceNumber().trim();
        if (invoices.existsBySupplierIdAndInvoiceNumber(input.supplierId(), invoiceNumber)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe una factura con ese número para el proveedor");
        }
        Supplier supplier = suppliers.findById(input.supplierId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found"));

        SupplierInvoice invoice = new SupplierInvoice();
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setInvoiceDate(input.invoiceDate() == null ? calendar.today() : input.invoiceDate());
        invoice.setSupplier(supplier);
        invoice.setStatus(input.status() == null ? SupplierInvoice.Status.PENDING : input.status());
        invoice.setNotes(input.notes());

        List<ReceivedLine> received = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (InvoiceLineInput inputLine : input.items()) {
            ReceivedLine receivedLine = receiveLine(invoice, inputLine);
            received.add(receivedLine);
            invoice.getItems().add(receivedLine.item());
            total = money(total.add(receivedLine.item().getLineTotal()));
        }

        invoice.setTotal(total);
        SupplierInvoice saved = invoices.save(invoice);
        movements.saveAll(received.stream().map(line -> purchaseMovement(saved, line)).toList());
        return saved;
    }

    private ReceivedLine receiveLine(SupplierInvoice invoice, InvoiceLineInput line) {
        if ((line.productId() == null) == (line.newProduct() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cada línea debe seleccionar un producto o completar uno nuevo");
        }
        Long supplierId = invoice.getSupplier().getId();
        Product product = line.newProduct() == null
                ? products.findById(line.productId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"))
                : createProduct(supplierId, line.newProduct());
        String requestedSku = line.newProduct() == null ? line.supplierSku() : line.newProduct().supplierSku();
        String supplierSku = resolveSupplierSku(product, supplierId, requestedSku);

        // Stock and its ledger use the same persisted precision. Round the single converted value
        // before summing, so multiple receipts of the same product also reconcile exactly.
        BigDecimal received = normalizeStockQuantity(product, line.quantity());
        product.setStock(product.getStock().add(received));
        // Current stock valuation follows receipt order, independent of the invoice date.
        product.setCostPrice(line.unitCost());

        SupplierInvoiceItem item = new SupplierInvoiceItem();
        item.setInvoice(invoice);
        item.setProduct(product);
        item.setSupplierSku(supplierSku);
        item.setQuantity(line.quantity());
        item.setUnitCost(line.unitCost());
        item.setLineTotal(money(line.quantity().multiply(line.unitCost())));
        return new ReceivedLine(item, received);
    }

    /** Round each persisted line before summing. Reject amounts outside numeric(14,2). */
    private BigDecimal money(BigDecimal amount) {
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
        if (value.precision() > 14) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El importe supera el máximo de la factura");
        }
        return value;
    }

    private Product createProduct(Long supplierId, NewInvoiceProductInput input) {
        String sku = input.sku().trim();
        String supplierSku = input.supplierSku().trim();
        if (products.existsBySku(sku)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El SKU interno ya existe: " + sku);
        }
        if (supplierSkus.existsBySupplierIdAndSkuAndProductIdNot(supplierId, supplierSku, -1L)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El SKU del proveedor ya pertenece a otro producto: " + supplierSku);
        }
        ProductInput productInput = new ProductInput(sku, input.name(), input.category(), input.unit(), input.minimumStock(),
                input.sellingPrice(), null, true, input.kegSizeLitres(),
                List.of(new SupplierSkuInput(supplierId, supplierSku)), input.volumeMl());
        return products.save(catalog.configure(new Product(), productInput));
    }

    private String resolveSupplierSku(Product product, Long supplierId, String requestedSku) {
        var supplierCodes = product.getSupplierSkus().stream()
                .filter(entry -> entry.getSupplier().getId().equals(supplierId))
                .map(ProductSupplierSku::getSku);
        if (requestedSku == null) {
            return supplierCodes.findFirst().orElse(null);
        }
        String code = requestedSku.trim();
        return supplierCodes.filter(code::equals).findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "El SKU no está asignado a este producto y proveedor"));
    }

    private BigDecimal normalizeStockQuantity(Product product, BigDecimal quantity) {
        if ("keg".equals(product.getUnit())) {
            Integer size = product.getKegSizeLitres();
            if (size == null || size <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El barril no tiene una capacidad válida");
            }
            quantity = quantity.multiply(BigDecimal.valueOf(size));
        }
        BigDecimal normalized = quantity.setScale(6, RoundingMode.HALF_UP);
        if (normalized.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La cantidad es demasiado pequeña para registrarse en stock");
        }
        return normalized;
    }

    private StockMovement purchaseMovement(SupplierInvoice invoice, ReceivedLine line) {
        StockMovement movement = StockMovement.record(line.item().getProduct(), StockMovement.Type.PURCHASE,
                line.stockQuantity(), "Supplier invoice " + invoice.getInvoiceNumber());
        movement.setReferenceType("INVOICE");
        movement.setReferenceId(invoice.getId());
        return movement;
    }

    private record ReceivedLine(SupplierInvoiceItem item, BigDecimal stockQuantity) {}
}
