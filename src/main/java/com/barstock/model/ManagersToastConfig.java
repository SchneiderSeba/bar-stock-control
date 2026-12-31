package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** Mapped for legacy H2 schema management; writes use transactional lease statements. */
@Entity
@Table(name="manager_toast_configs",uniqueConstraints={@UniqueConstraint(name="uq_toast_config_location",columnNames="location_id"),@UniqueConstraint(name="uq_toast_restaurant",columnNames="restaurant_guid")})
public class ManagersToastConfig {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="location_id",nullable=false) private BarLocation location;
    @Column(nullable=false,length=36) private String restaurantGuid;
    @Column(nullable=false,length=2048) private String credentialCipher;
    @Column(nullable=false) private boolean autoEnabled;
    @Column(nullable=false) private LocalDate firstDay;
    private LocalDate finalDay;
    @Column(nullable=false) private long revision;
    @Column(length=36) private String leaseToken;
    private Instant leaseUntil;
    private Instant lastAttempt;
    private LocalDate lastAttemptDay;
    @Column(length=250) private String lastError;
    protected ManagersToastConfig(){}
}
