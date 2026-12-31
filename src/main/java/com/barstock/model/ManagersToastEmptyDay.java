package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** Explicit operator corroboration; it is never evidence by itself of a successful API read. */
@Entity
@Table(name="manager_toast_empty_days",uniqueConstraints=@UniqueConstraint(name="uq_toast_empty_day",columnNames={"location_id","business_date"}))
public class ManagersToastEmptyDay {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="location_id",nullable=false) private BarLocation location;
    @Column(nullable=false,length=36) private String restaurantGuid;
    @Column(nullable=false) private LocalDate businessDate;
    @Column(nullable=false,length=180) private String actor;
    @Column(nullable=false,length=250) private String reason;
    @Column(nullable=false) private Instant confirmedAt;
    protected ManagersToastEmptyDay(){}
}
