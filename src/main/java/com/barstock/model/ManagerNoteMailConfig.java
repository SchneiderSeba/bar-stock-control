package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;

@Entity
@Table(name="manager_note_mail_config")
public class ManagerNoteMailConfig {
    // One row per registered location. Tenant isolation and composite FK are installed by the owner migration.
    @Id private Long id;
    @Column(nullable=false) private long revision;
    @Column(nullable=false,length=1810) private String recipients;
    @Column(nullable=false,length=180) private String updatedBy;
    @Column(nullable=false) private Instant updatedAt;
    protected ManagerNoteMailConfig(){}
    public ManagerNoteMailConfig(Long locationId){this.id=locationId;this.revision=0;this.recipients="";}
    public Long getId(){return id;}
    public long getRevision(){return revision;}
    public List<String> recipients(){return recipients.isEmpty()?List.of():List.of(recipients.split("\n",-1));}
    public void edit(List<String> valid,String actor,Instant now){
        recipients=String.join("\n",valid);revision=Math.addExact(revision,1);updatedBy=actor;updatedAt=now;
    }
}
