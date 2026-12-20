package com.barstock.model;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "start_date"))
public class TipPeriod {
    public enum Status { DRAFT, CONFIRMED, PAID }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "start_date", nullable = false) private LocalDate startDate;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status = Status.DRAFT;
    @Column(columnDefinition = "text") private String payoutSnapshot;
    public String getPayoutSnapshot() { return payoutSnapshot; }
    public void setPayoutSnapshot(String value) { payoutSnapshot = value; }
    public Long getId() { return id; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate value) { startDate = value; }
    public Status getStatus() { return status; }
    public void setStatus(Status value) { status = value; }
}
