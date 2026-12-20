package com.barstock.model;

import jakarta.persistence.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

@Entity
@Table(name = "products")
public class Product {
    @Version private long version;
    @OneToMany(mappedBy="product",cascade=CascadeType.ALL,orphanRemoval=true,fetch=FetchType.EAGER)
    private java.util.List<ProductSupplierSku> supplierSkus = new java.util.ArrayList<>();
    public java.util.List<ProductSupplierSku> getSupplierSkus() {
        if (supplierSkus.isEmpty() && supplier != null) {
            ProductSupplierSku legacy=new ProductSupplierSku();
            legacy.setProduct(this); legacy.setSupplier(supplier); legacy.setSku(sku);
            return java.util.List.of(legacy);
        }
        return supplierSkus;
    }
    public void replaceSupplierSkus(java.util.List<ProductSupplierSku> entries) {
        supplierSkus.removeIf(existing -> !entries.contains(existing));
        entries.forEach(entry -> { entry.setProduct(this); if(!supplierSkus.contains(entry)) supplierSkus.add(entry); });
    }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @NotBlank @Column(nullable = false, unique = true)
    private String sku;
    @JsonIgnore @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.LONGVARBINARY) private byte[] imageData;
    @JsonIgnore private String imageContentType;
    private String imageVersion;
    @NotBlank @Column(nullable = false)
    private String name;
    @NotBlank @Column(nullable = false)
    private String category;
    @NotBlank @Column(nullable = false)
    private String unit = "unit";
    private Integer kegSizeLitres;
    private Integer volumeMl;
    public Integer getVolumeMl() { return volumeMl; }
    public void setVolumeMl(Integer volumeMl) { this.volumeMl=volumeMl; }
    @DecimalMin("0.0") @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal stock = BigDecimal.ZERO;
    @Column(precision = 18, scale = 6)
    private BigDecimal stockOpeningQuantity;
    private String stockOpeningUnit;
    @JsonIgnore public BigDecimal getStockOpeningQuantity() { return stockOpeningQuantity; }
    @JsonIgnore public String getStockOpeningUnit() { return stockOpeningUnit; }

    /** Only call on creation with a known opening, never to infer missing historical stock. */
    public void recordStockOpening() {
        if (id != null || stockOpeningQuantity != null) {
            throw new IllegalStateException("Stock opening can only be recorded on creation");
        }
        stockOpeningQuantity = stock;
        stockOpeningUnit = getStockQuantityUnit();
    }

    /** Unit in which the stock and ledger quantities are stored, not the purchase unit. */
    @JsonIgnore public String getStockQuantityUnit() { return stockQuantityUnit(unit); }

    public static String stockQuantityUnit(String unit) {
        if (unit == null || unit.isBlank()) return null;
        String format = unit.trim();
        return "keg".equalsIgnoreCase(format) || "l".equalsIgnoreCase(format) ? "L"
                : "ml".equalsIgnoreCase(format) ? "ml" : format;
    }

    @DecimalMin("0.0") @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal minimumStock = BigDecimal.ZERO;
    @DecimalMin("0.0") @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal costPrice = BigDecimal.ZERO;
    @DecimalMin("0.0") @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal sellingPrice = BigDecimal.ZERO;
    @ManyToOne(fetch = FetchType.EAGER)
    private Supplier supplier;
    @Column(nullable = false)
    private boolean active = true;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public byte[] getImageData() { return imageData; }
    public void setImageData(byte[] data) { this.imageData = data; }
    public String getImageContentType() { return imageContentType; }
    public void setImageContentType(String type) { this.imageContentType = type; }
    public String getImageVersion() { return imageVersion; }
    public void setImageVersion(String version) { this.imageVersion = version; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public Integer getKegSizeLitres() { return kegSizeLitres; }
    public void setKegSizeLitres(Integer size) { this.kegSizeLitres = size; }
    @JsonIgnore public BigDecimal getPricedQuantity() {
        return "keg".equals(unit) ? stock.divide(BigDecimal.valueOf(kegSizeLitres), java.math.MathContext.DECIMAL64) : stock;
    }
    public BigDecimal getStock() { return stock; }
    public void setStock(BigDecimal stock) { this.stock = stock; }
    public BigDecimal getMinimumStock() { return minimumStock; }
    public void setMinimumStock(BigDecimal minimumStock) { this.minimumStock = minimumStock; }
    public BigDecimal getCostPrice() { return costPrice; }
    public void setCostPrice(BigDecimal costPrice) { this.costPrice = costPrice; }
    public BigDecimal getSellingPrice() { return sellingPrice; }
    public void setSellingPrice(BigDecimal sellingPrice) { this.sellingPrice = sellingPrice; }
    public Supplier getSupplier() { return supplier; }
    public void setSupplier(Supplier supplier) { this.supplier = supplier; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
