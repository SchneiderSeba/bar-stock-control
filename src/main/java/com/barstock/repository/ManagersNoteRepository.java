package com.barstock.repository;

import com.barstock.model.ManagersNote;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ManagersNoteRepository extends JpaRepository<ManagersNote,Long> {
    Optional<ManagersNote> findByLocationIdAndDate(Long locationId,LocalDate date);
    List<ManagersNote> findByLocationIdAndDateBetweenOrderByDateAsc(Long locationId,LocalDate start,LocalDate end);
}
