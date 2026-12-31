package com.barstock.model;

import jakarta.persistence.*;
import java.time.LocalDate;

/** One irreversible receipt per stable check hash and location. */
@Entity
@Table(name="manager_toast_receipts",uniqueConstraints=@UniqueConstraint(name="uq_toast_check",columnNames={"location_id","check_key"}))
public class ManagersToastReceipt {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="location_id",nullable=false) private BarLocation location;
    @Column(nullable=false,length=64) private String checkKey;
    @Column(nullable=false) private LocalDate originDate;
    @Column(nullable=false,length=12) private String status;
    private LocalDate publishedDate;
    protected ManagersToastReceipt(){}
}
