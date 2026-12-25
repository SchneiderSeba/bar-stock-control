package com.barstock.api;

import com.barstock.model.*;
import com.barstock.repository.*;
import com.barstock.service.DashboardQuery;
import com.barstock.service.StockReconciliation;
import com.barstock.service.InvoiceReceiving;
import com.barstock.service.ProductCatalog;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.UUID;
import java.util.Arrays;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ApiController {
    private final ProductRepository products;
    private final SupplierRepository suppliers;
    private final InvoiceRepository invoices;
    private final StockMovementRepository movements;
    private final ProductSupplierSkuRepository supplierSkus;
    private final ProductCatalog catalog;
    private final InvoiceReceiving receiving;
    private final DashboardQuery dashboardQuery;
    private final StockReconciliation stockReconciliation;

    public ApiController(ProductRepository products, SupplierRepository suppliers, InvoiceRepository invoices,
                         StockMovementRepository movements, ProductSupplierSkuRepository supplierSkus,
                         ProductCatalog catalog, InvoiceReceiving receiving, DashboardQuery dashboardQuery,
                         StockReconciliation stockReconciliation) {
        this.products = products;
        this.suppliers = suppliers;
        this.invoices = invoices;
        this.movements = movements;
        this.supplierSkus = supplierSkus;
        this.catalog = catalog;
        this.receiving = receiving;
        this.dashboardQuery = dashboardQuery;
        this.stockReconciliation = stockReconciliation;
    }

    @GetMapping("/health") public Map<String, String> health() { return Map.of("status", "ok"); }

    @GetMapping("/products") public List<Product> listProducts() { return products.findAllByOrderByNameAsc(); }
    private static final int MOVEMENT_PAGE_SIZE = 25;

    /** Legacy list contract. The product view uses the bounded /page endpoint. */
    @GetMapping("/products/{id}/movements")
    public List<MovementView> productMovements(@PathVariable Long id) {
        if (!products.existsById(id)) throw notFound("Product");
        return movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id).stream()
                .map(MovementView::from).toList();
    }

    @GetMapping("/products/{id}/movements/page")
    public MovementPage productMovements(@PathVariable Long id, @RequestParam(required = false) String after) {
        if (!products.existsById(id)) throw notFound("Product");
        var page = PageRequest.of(0, MOVEMENT_PAGE_SIZE + 1);
        List<StockMovement> results;
        if (after == null) {
            results = movements.findAllByProductIdOrderByCreatedAtDescIdDesc(id, page);
        } else {
            var cursor = MovementCursor.parse(after);
            results = movements.findOlder(id, cursor.time(), cursor.id(), page);
        }
        var rows = results.stream().limit(MOVEMENT_PAGE_SIZE).map(MovementView::from).toList();
        var last = results.size() > MOVEMENT_PAGE_SIZE ? rows.get(MOVEMENT_PAGE_SIZE - 1) : null;
        return new MovementPage(rows, last == null ? null : last.createdAt() + "|" + last.id());
    }

    private record MovementCursor(Instant time, long id) {
        private static MovementCursor parse(String value) {
            try {
                var parts = value.length() <= 60 ? value.split("[|]", -1) : new String[0];
                if (parts.length == 2) {
                    var time = Instant.parse(parts[0]);
                    var id = Long.parseLong(parts[1]);
                    if (id > 0 && time.getEpochSecond() >= -62135596800L && time.getEpochSecond() < 253402300800L)
                        return new MovementCursor(time, id);
                }
            } catch (DateTimeParseException | NumberFormatException ignored) {
                // Invalid cursor.
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cursor de movimientos inválido.");
        }
    }

    public record MovementPage(List<MovementView> items, String nextCursor) {}
    public record MovementView(Long id, StockMovement.Type movementType, BigDecimal quantityChange,
                               String quantityUnit, String referenceType, Long referenceId, String reason, Instant createdAt) {
        private static MovementView from(StockMovement movement) {
            return new MovementView(movement.getId(), movement.getMovementType(), movement.getQuantityChange(),
                    movement.getQuantityUnit(), movement.getReferenceType(), movement.getReferenceId(),
                    movement.getReason(), movement.getCreatedAt());
        }
    }
    @GetMapping("/products/{id}/reconciliation")
    public StockReconciliation.Result reconcileStock(@PathVariable Long id) {
        return stockReconciliation.read(id);
    }
    @PostMapping("/products") @ResponseStatus(HttpStatus.CREATED)
    @Transactional public Product createProduct(@Valid @RequestBody ProductInput input) { return products.save(catalog.configure(new Product(), input)); }
    @PostMapping("/products/bulk") @ResponseStatus(HttpStatus.CREATED)
    @Transactional public List<Product> createProductsBulk(@Valid @RequestBody BulkProductInput input) {
        suppliers.findById(input.supplierId()).orElseThrow(() -> notFound("Supplier"));
        List<String> candidates = input.products().stream().map(line -> line.sku().trim()).distinct().toList();
        java.util.Set<String> existingSkus = new java.util.HashSet<>(products.findExistingSkus(candidates));
        java.util.Set<String> batchSkus=new java.util.HashSet<>(),batchSupplierSkus=new java.util.HashSet<>();
        List<ProductInput> normalized=new java.util.ArrayList<>();
        for(BulkProductLineInput line:input.products()) {
            String sku=line.sku().trim(),supplierSku=line.supplierSku().trim();
            if(!batchSkus.add(sku))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"SKU interno repetido en la carga: "+sku);
            if(existingSkus.contains(sku))throw new ResponseStatusException(HttpStatus.CONFLICT,"El SKU interno ya existe: "+sku);
            if(!batchSupplierSkus.add(supplierSku))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"SKU del proveedor repetido en la carga: "+supplierSku);
            if(supplierSkus.existsBySupplierIdAndSkuAndProductIdNot(input.supplierId(),supplierSku,-1L))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"El SKU del proveedor ya existe: "+supplierSku);
            normalized.add(new ProductInput(sku,line.name().trim(),line.category().trim(),line.unit().trim(),line.minimumStock(),line.sellingPrice(),
                null,true,line.kegSizeLitres(),List.of(new SupplierSkuInput(input.supplierId(),supplierSku)),line.volumeMl()));
        }
        List<Product> created=normalized.stream().map(line->products.save(catalog.configure(new Product(),line))).toList();
        products.flush();
        return created;
    }
    @PutMapping("/products/{id}") @Transactional public Product updateProduct(@PathVariable Long id, @Valid @RequestBody ProductInput input) {
        return products.save(catalog.configure(product(id), input));
    }
    @GetMapping("/products/{id}/image") public ResponseEntity<byte[]> image(@PathVariable Long id) {
        Product p = product(id);
        if (p.getImageData() == null) throw notFound("Image");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(p.getImageContentType()))
                .header("Cache-Control", "private, no-cache").body(p.getImageData());
    }
    @PostMapping(value = "/products/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Product uploadImage(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La imagen debe pesar como máximo 2 MB");
        byte[] data = file.getBytes();
        String type;
        if (data.length >= 8 && Arrays.equals(Arrays.copyOf(data, 8), new byte[]{(byte)137,80,78,71,13,10,26,10})) type = "image/png";
        else if (data.length >= 3 && data[0] == (byte)255 && data[1] == (byte)216 && data[2] == (byte)255) type = "image/jpeg";
        else if (data.length >= 12 && data[0]=='R' && data[1]=='I' && data[2]=='F' && data[3]=='F'
                && data[8]=='W' && data[9]=='E' && data[10]=='B' && data[11]=='P') type = "image/webp";
        else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona una imagen PNG, JPEG o WebP");
        Product p = product(id); p.setImageData(data); p.setImageContentType(type); p.setImageVersion(UUID.randomUUID().toString());
        return products.save(p);
    }
    @DeleteMapping("/products/{id}/image") public Product deleteImage(@PathVariable Long id) {
        Product p = product(id); p.setImageData(null); p.setImageContentType(null); p.setImageVersion(null); return products.save(p);
    }
    /** Legacy clients keep their response contract; new clients use only the idempotent route. */
    @PostMapping("/products/{id}/adjust") @Transactional
    public Product adjustStock(@PathVariable Long id, @RequestBody StockAdjustment input) {
        Product product = lockedProduct(id);
        applyAdjustment(product, normalizedQuantity(input.quantity(), HttpStatus.BAD_REQUEST),
                normalizedReason(input.reason(), HttpStatus.BAD_REQUEST), null, null, HttpStatus.BAD_REQUEST);
        return product;
    }

    public record AdjustmentReceipt(String requestId, Long movementId) {}

    @PostMapping("/products/{id}/adjust/idempotent") @Transactional
    public AdjustmentReceipt adjustStockIdempotently(@PathVariable Long id,
            @Valid @RequestBody IdempotentStockAdjustment input, java.security.Principal principal) {
        String actor = principal.getName();
        if (!actor.equals(input.expectedActor()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La cuenta de la operación no coincide con la sesión");
        String requestId = input.requestId().toString();
        BigDecimal quantity = normalizedQuantity(input.quantity(), HttpStatus.UNPROCESSABLE_ENTITY);
        String reason = normalizedReason(input.reason(), HttpStatus.UNPROCESSABLE_ENTITY);
        // Same-product attempts serialize before querying the existing movement. UUID uniqueness
        // also rolls back concurrently reused IDs across products/actors in the same workspace.
        Product product = lockedProduct(id);
        var previous = movements.findByAdjustmentRequestId(requestId);
        if (previous.isPresent()) {
            StockMovement movement = previous.get();
            if (!movement.getProduct().getId().equals(id) || !actor.equals(movement.getAdjustmentActor())
                    || !reason.equals(movement.getReason()) || quantity.compareTo(movement.getQuantityChange()) != 0)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La referencia ya pertenece a otro ajuste");
            return new AdjustmentReceipt(requestId, movement.getId());
        }
        try {
            StockMovement movement = applyAdjustment(product, quantity, reason, requestId, actor, HttpStatus.UNPROCESSABLE_ENTITY);
            return new AdjustmentReceipt(requestId, movement.getId());
        } catch (org.springframework.dao.DataIntegrityViolationException collision) {
            // A concurrent reuse across product locks cannot commit either its delta or movement.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No se pudo registrar la referencia del ajuste", collision);
        }
    }

    private Product lockedProduct(Long id) {
        products.lockStockBalance(id).orElseThrow(() -> notFound("Product"));
        return product(id);
    }

    private BigDecimal normalizedQuantity(BigDecimal raw, HttpStatus rejected) {
        if (raw == null || raw.signum() >= 0)
            throw new ResponseStatusException(rejected, "Las entradas de stock deben registrarse mediante una factura. Para una salida, ingresa una cantidad negativa");
        BigDecimal quantity = raw.setScale(6, java.math.RoundingMode.HALF_UP);
        if (quantity.signum() == 0 || quantity.precision() > 18)
            throw new ResponseStatusException(rejected, "Cantidad fuera del rango permitido");
        return quantity;
    }

    private String normalizedReason(String raw, HttpStatus rejected) {
        if (raw == null || raw.isBlank() || raw.trim().length() > 255)
            throw new ResponseStatusException(rejected, "Ingresa un motivo de hasta 255 caracteres");
        return raw.trim();
    }

    private StockMovement applyAdjustment(Product product, BigDecimal quantity, String reason,
            String requestId, String actor, HttpStatus rejected) {
        BigDecimal next = product.getStock().add(quantity);
        if (next.signum() < 0) throw new ResponseStatusException(rejected, "Stock cannot be negative");
        product.setStock(next);
        StockMovement movement = StockMovement.record(product, StockMovement.Type.ADJUSTMENT, quantity, reason);
        if (requestId != null) movement.identifyAdjustment(requestId, actor);
        movements.saveAndFlush(movement);
        return movement;
    }

    @GetMapping("/suppliers") public List<Supplier> listSuppliers() { return suppliers.findAllByOrderByNameAsc(); }
    @PostMapping("/suppliers") @ResponseStatus(HttpStatus.CREATED)
    public Supplier createSupplier(@Valid @RequestBody Supplier supplier) { supplier.setId(null); return suppliers.save(supplier); }
    @PutMapping("/suppliers/{id}") public Supplier updateSupplier(@PathVariable Long id,@Valid @RequestBody Supplier input) {
        Supplier supplier=suppliers.findById(id).orElseThrow(() -> notFound("Supplier"));
        supplier.setName(input.getName()); supplier.setContactName(input.getContactName());
        supplier.setEmail(input.getEmail()); supplier.setPhone(input.getPhone()); supplier.setTaxId(input.getTaxId());
        return suppliers.save(supplier);
    }

    @GetMapping("/invoices") @Transactional public List<SupplierInvoice> listInvoices() {
        List<SupplierInvoice> result=invoices.findAllByOrderByInvoiceDateDescIdDesc();
        result.forEach(invoice -> invoice.getItems().forEach(item -> item.getProduct().getSupplierSkus().size()));
        return result;
    }
    @PostMapping("/invoices") @ResponseStatus(HttpStatus.CREATED)
    public SupplierInvoice createInvoice(@Valid @RequestBody InvoiceInput input) {
        return receiving.receive(input);
    }

    @GetMapping("/dashboard") public DashboardQuery.Dashboard dashboard() {
        return dashboardQuery.read();
    }

    private Product product(Long id) { return products.findById(id).orElseThrow(() -> notFound("Product")); }
    private ResponseStatusException notFound(String type) { return new ResponseStatusException(HttpStatus.NOT_FOUND, type + " not found"); }
    public record ProductInput(@NotBlank @Size(max=50) String sku,
            @NotBlank @Size(max=140) String name, @NotBlank @Size(max=80) String category, @NotBlank @Size(max=30) String unit,
            @NotNull @DecimalMin("0") BigDecimal minimumStock,
            @NotNull @DecimalMin("0") BigDecimal sellingPrice,
            Long supplierId, boolean active, Integer kegSizeLitres, List<@Valid SupplierSkuInput> supplierSkus, @Min(1) Integer volumeMl) {}
    public record BulkProductInput(@NotNull Long supplierId,@NotEmpty @Size(max=100) List<@Valid BulkProductLineInput> products) {}
    public record BulkProductLineInput(@NotBlank @Size(max=50) String sku,@NotBlank @Size(max=50) String supplierSku,
            @NotBlank @Size(max=140) String name,@NotBlank @Size(max=80) String category,@NotBlank @Size(max=30) String unit,
            @NotNull @DecimalMin("0") BigDecimal minimumStock,@NotNull @DecimalMin("0") BigDecimal sellingPrice,
            Integer kegSizeLitres,@Min(1) Integer volumeMl) {}
    public record SupplierSkuInput(@NotNull Long supplierId,@NotBlank @Size(max=50) String sku) {}
    public record StockAdjustment(BigDecimal quantity, String reason) {}
    public record IdempotentStockAdjustment(@NotNull UUID requestId, BigDecimal quantity, String reason,
                                            @NotBlank @Size(max=180) String expectedActor) {}
    public record NewInvoiceProductInput(@NotBlank @Size(max=50) String sku,@NotBlank @Size(max=50) String supplierSku,
            @NotBlank @Size(max=140) String name,@NotBlank @Size(max=80) String category,@NotBlank @Size(max=30) String unit,
            @NotNull @DecimalMin("0") BigDecimal minimumStock,@NotNull @DecimalMin("0") BigDecimal sellingPrice,
            Integer kegSizeLitres,@Min(1) Integer volumeMl) {}
    public record InvoiceLineInput(Long productId, @Valid NewInvoiceProductInput newProduct,
            @NotNull @DecimalMin(value="0", inclusive=false) @Digits(integer=9, fraction=3) BigDecimal quantity,
            @NotNull @DecimalMin("0") @Digits(integer=10, fraction=2) BigDecimal unitCost, @Size(max=50) String supplierSku) {}
    public record InvoiceInput(@NotBlank String invoiceNumber, @NotNull Long supplierId, LocalDate invoiceDate, SupplierInvoice.Status status, String notes, @NotEmpty List<@Valid InvoiceLineInput> items) {}
}
