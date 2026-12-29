package com.barstock.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name="planned_shifts", indexes={
    @Index(name="ix_planned_shift_start",columnList="starts_at"),
    @Index(name="ix_planned_shift_employee_start",columnList="employee_id,starts_at")
})
public class PlannedShift {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Version @Column(nullable=false) private Long version;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="employee_id",nullable=false) private TipEmployee employee;
    @Column(name="starts_at",nullable=false) private LocalDateTime startsAt;
    @Column(name="ends_at",nullable=false) private LocalDateTime endsAt;
    @Column(length=250) private String note;
    public Long getId(){return id;}
    public Long getVersion(){return version;}
    public TipEmployee getEmployee(){return employee;}
    public void setEmployee(TipEmployee value){employee=value;}
    public LocalDateTime getStartsAt(){return startsAt;}
    public void setStartsAt(LocalDateTime value){startsAt=value;}
    public LocalDateTime getEndsAt(){return endsAt;}
    public void setEndsAt(LocalDateTime value){endsAt=value;}
    public String getNote(){return note;}
    public void setNote(String value){note=value;}
}
