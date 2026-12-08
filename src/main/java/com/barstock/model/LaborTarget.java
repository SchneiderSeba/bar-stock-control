package com.barstock.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity @Table(name="labor_targets",uniqueConstraints=@UniqueConstraint(columnNames={"period_type","start_date"}))
public class LaborTarget {
    public enum PeriodType { WEEK, MONTH }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Enumerated(EnumType.STRING) @Column(name="period_type",nullable=false) private PeriodType periodType;
    @Column(name="start_date",nullable=false) private LocalDate startDate;
    @Column(nullable=false,precision=10,scale=2) private BigDecimal expectedHours;
    public Long getId(){return id;}
    public PeriodType getPeriodType(){return periodType;} public void setPeriodType(PeriodType value){periodType=value;}
    public LocalDate getStartDate(){return startDate;} public void setStartDate(LocalDate value){startDate=value;}
    public BigDecimal getExpectedHours(){return expectedHours;} public void setExpectedHours(BigDecimal value){expectedHours=value;}
}
