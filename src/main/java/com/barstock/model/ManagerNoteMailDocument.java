package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;

/** Exact final PDF bytes, stored once per report regardless of recipient count. */
@Entity
@Table(name="manager_note_mail_documents")
public class ManagerNoteMailDocument {
    @Id private Long id; // daily report primary key
    @Column(nullable=false) private Long locationId;
    @Column(nullable=false,length=120) private String locationName;
    @Column(nullable=false) private LocalDate reportDate;
    @Column(nullable=false) private long reportRevision;
    @Column(nullable=false,length=64) private String contentHash;
    @Column(nullable=false,length=2097152) private String pdf;
    @Column(nullable=false) private Instant createdAt;
    protected ManagerNoteMailDocument(){}
    public ManagerNoteMailDocument(Long id,Long locationId,String locationName,LocalDate reportDate,long revision,
                                   String hash,byte[] content,Instant now){
        this.id=id;this.locationId=locationId;this.locationName=locationName;this.reportDate=reportDate;this.reportRevision=revision;
        this.contentHash=hash;this.pdf=Base64.getEncoder().encodeToString(content);this.createdAt=now;
    }
    public Long getId(){return id;}
    public Long getLocationId(){return locationId;}
    public String getLocationName(){return locationName;}
    public LocalDate getReportDate(){return reportDate;}
    public long getReportRevision(){return reportRevision;}
    public String getContentHash(){return contentHash;}
    public byte[] content(){return Base64.getDecoder().decode(pdf);}
}
