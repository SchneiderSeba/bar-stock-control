package com.barstock.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Only verified aggregates and diagnostics, never the source response. */
@Entity
@Table(name="manager_toast_sales",uniqueConstraints=@UniqueConstraint(name="uq_toast_sales_day",columnNames={"location_id","business_date"}))
public class ManagersToastSales {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="location_id",nullable=false) private BarLocation location;
    @Column(nullable=false) private LocalDate businessDate;
    @Column(nullable=false,length=12) private String status;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal todayFood;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal todayTotal;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal priorFood;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal priorTotal;
    @Column(nullable=false) private Instant updatedAt;
    @Column(nullable=false) private int pendingChecks;
    @Column(nullable=false) private int carriedChecks;
    @Column(nullable=false) private int missingChecks;
    @Column(nullable=false) private int duplicateChecks;
    @Column(nullable=false) private int historicalPending;
    @Column(nullable=false) private int unknownCategories;
    protected ManagersToastSales(){}
}
