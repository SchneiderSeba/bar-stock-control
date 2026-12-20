package com.barstock.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A singleton row per schema; infrastructure, not part of the tip ledger. */
@Entity
@Table(name = "tip_period_creation_lock")
public class TipPeriodCreationGate {
    @Id
    private Integer id;

    protected TipPeriodCreationGate() {}
}
