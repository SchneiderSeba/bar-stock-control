package com.barstock.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One immutable, manually confirmed full settlement; never initiates a transfer. */
@Entity
@Table(name = "invoice_payments", uniqueConstraints = @UniqueConstraint(columnNames = "invoice_id"))
public class InvoicePayment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    private SupplierInvoice invoice;
    @Column(nullable = false) private LocalDate paymentDate;
    @Column(nullable = false) private Instant recordedAt;
    @Column(nullable = false) private String recordedBy;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private SupplierInvoice.Status previousStatus;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    private String reference;

    protected InvoicePayment() {}

    public InvoicePayment(SupplierInvoice invoice, LocalDate paymentDate, Instant recordedAt, String recordedBy,
                          String reference) {
        this.invoice = invoice;
        this.paymentDate = paymentDate;
        this.recordedAt = recordedAt;
        this.recordedBy = recordedBy;
        this.previousStatus = invoice.getStatus();
        this.amount = invoice.getTotal();
        this.reference = reference;
    }
    public Long getId() { return id; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public Instant getRecordedAt() { return recordedAt; }
    public String getRecordedBy() { return recordedBy; }
    public SupplierInvoice.Status getPreviousStatus() { return previousStatus; }
    public BigDecimal getAmount() { return amount; }
    public String getReference() { return reference; }
}
