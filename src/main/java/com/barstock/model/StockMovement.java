package com.barstock.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "stock_movements", uniqueConstraints = @UniqueConstraint(name = "uk_stock_adjustment_request", columnNames = "adjustment_request_id"))
public class StockMovement {
    public enum Type { PURCHASE, SALE, ADJUSTMENT, WASTE }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private Product product;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Type movementType;
    @Column(nullable = false, precision = 18, scale = 6) private BigDecimal quantityChange;
    private String quantityUnit;
    private String referenceType;
    private Long referenceId;
    private String reason;
    @Column(length = 36) private String adjustmentRequestId;
    @Column(length = 180) private String adjustmentActor;
    @Column(nullable = false) private Instant createdAt = Instant.now();

    public static StockMovement record(Product product, Type type, BigDecimal quantity, String reason) {
        StockMovement movement = new StockMovement();
        movement.product = product;
        movement.movementType = type;
        movement.quantityChange = quantity;
        movement.quantityUnit = product.getStockQuantityUnit();
        movement.reason = reason;
        return movement;
    }

    public void identifyAdjustment(String requestId, String actor) {
        this.adjustmentRequestId = requestId;
        this.adjustmentActor = actor;
    }
    public String getAdjustmentRequestId() { return adjustmentRequestId; }
    public String getAdjustmentActor() { return adjustmentActor; }

    public String getQuantityUnit() { return quantityUnit; }
    public Long getId() { return id; }
    public Product getProduct() { return product; }
    public void setProduct(Product product) { this.product = product; }
    public Type getMovementType() { return movementType; }
    public void setMovementType(Type movementType) { this.movementType = movementType; }
    public BigDecimal getQuantityChange() { return quantityChange; }
    public void setQuantityChange(BigDecimal quantityChange) { this.quantityChange = quantityChange; }
    public String getReferenceType() { return referenceType; }
    public void setReferenceType(String referenceType) { this.referenceType = referenceType; }
    public Long getReferenceId() { return referenceId; }
    public void setReferenceId(Long referenceId) { this.referenceId = referenceId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Instant getCreatedAt() { return createdAt; }
}
