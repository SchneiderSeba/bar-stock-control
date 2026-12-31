package com.barstock.managersnotes;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** DTO shared by the report screen and document service; no credentials or user emails. */
public record ManagersNoteView(Long id,Long locationId,String locationName,LocalDate date,long revision,String state,
        List<SectionView> sections,List<ChecklistView> checklist,String finalizedBy,Instant finalizedAt) {
    public record SectionView(String key,String responsible,List<NoteView> notes){}
    public record NoteView(String id,String text,String author,String initials,Instant updatedAt){}
    /** Optional snapshots are omitted, not emitted as null: old documents keep their exact JSON fingerprint. */
    public record ChecklistView(String key,String label,String category,boolean completed,String author,String initials,Instant completedAt,
            @JsonInclude(JsonInclude.Include.NON_NULL) Long managerId,
            @JsonInclude(JsonInclude.Include.NON_NULL) String managerName,
            @JsonInclude(JsonInclude.Include.NON_NULL) String managerInitials,
            @JsonInclude(JsonInclude.Include.NON_NULL) Long recordedById){
        public ChecklistView(String key,String label,String category,boolean completed,String author,String initials,Instant completedAt){
            this(key,label,category,completed,author,initials,completedAt,null,null,null,null);
        }
    }
}
