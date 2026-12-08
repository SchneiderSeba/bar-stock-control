package com.barstock.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.math.BigDecimal;

@Entity @Table(name="shift_entries",uniqueConstraints=@UniqueConstraint(columnNames={"employee_id","shift_date"}))
public class ShiftEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional=false) private TipEmployee employee;
    @Column(name="shift_date",nullable=false) private LocalDate day;
    @Column(nullable=false,precision=5,scale=2) private BigDecimal hours;
    @Column(length=250) private String note;
    public Long getId(){return id;}
    public TipEmployee getEmployee(){return employee;}
    public void setEmployee(TipEmployee value){employee=value;}
    public LocalDate getDay(){return day;}
    public void setDay(LocalDate value){day=value;}
    public BigDecimal getHours(){return hours;}
    public void setHours(BigDecimal value){hours=value;}
    public String getNote(){return note;}
    public void setNote(String value){note=value;}
}
