package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** A day's manager-authored report; Toast observations are deliberately separate. */
@Entity
@Table(name="managers_notes", uniqueConstraints=@UniqueConstraint(name="managers_notes_location_date_uk",columnNames={"location_id","report_date"}))
public class ManagersNote {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="location_id",nullable=false) private Long locationId;
    @Column(name="location_name",nullable=false,length=120) private String locationName;
    @Column(name="report_date",nullable=false) private LocalDate date;
    @Column(nullable=false) private long revision;
    @Column(nullable=false,length=12) private String state="DRAFT";
    @Column(name="content",nullable=false,columnDefinition="text") private String content;
    @Column(length=120) private String finalizedBy;
    private Instant finalizedAt;

    protected ManagersNote(){}
    public ManagersNote(Long locationId,String locationName,LocalDate date,String content){this.locationId=locationId;this.locationName=locationName;this.date=date;this.content=content;}
    public Long getId(){return id;}
    public Long getLocationId(){return locationId;}
    public String getLocationName(){return locationName;}
    public LocalDate getDate(){return date;}
    public long getRevision(){return revision;}
    public String getState(){return state;}
    public String getContent(){return content;}
    public String getFinalizedBy(){return finalizedBy;}
    public Instant getFinalizedAt(){return finalizedAt;}
    public void edit(String content){this.content=content;revision++;}
    public void finalizeReport(String actor,Instant now){finalizeReport(actor,now,content);}
    public void finalizeReport(String actor,Instant now,String finalContent){content=finalContent;state="FINALIZED";finalizedBy=actor;finalizedAt=now;revision++;}
}
