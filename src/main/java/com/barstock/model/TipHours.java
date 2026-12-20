package com.barstock.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"period_id", "employee_id", "tip_date"}),
        indexes = @Index(name = "tip_hours_employee_period_idx", columnList = "employee_id, period_id"))
public class TipHours {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private TipPeriod period;
    @ManyToOne(optional = false) private TipEmployee employee;
    @Column(name = "tip_date", nullable = false) private LocalDate day;
    @Column(nullable = false, precision = 6, scale = 2) private BigDecimal hours = BigDecimal.ZERO;
    public TipPeriod getPeriod() { return period; }
    public void setPeriod(TipPeriod value) { period = value; }
    public TipEmployee getEmployee() { return employee; }
    public void setEmployee(TipEmployee value) { employee = value; }
    public LocalDate getDay() { return day; }
    public void setDay(LocalDate value) { day = value; }
    public BigDecimal getHours() { return hours; }
    public void setHours(BigDecimal value) { hours = value; }
}
