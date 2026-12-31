package com.barstock.managersnotes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** DTO shared by the report screen and document service; no credentials or user emails. */
public record ManagersNoteView(Long id,Long locationId,String locationName,LocalDate date,long revision,String state,
        List<SectionView> sections,List<ChecklistView> checklist,String finalizedBy,Instant finalizedAt) {
    public record SectionView(String key,String responsible,List<NoteView> notes){}
    public record NoteView(String id,String text,String author,String initials,Instant updatedAt){}
    public record ChecklistView(String key,String label,String category,boolean completed,String author,String initials,Instant completedAt){}
}
