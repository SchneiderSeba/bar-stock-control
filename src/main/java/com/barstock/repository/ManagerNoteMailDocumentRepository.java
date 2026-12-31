package com.barstock.repository;
import com.barstock.model.ManagerNoteMailDocument;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ManagerNoteMailDocumentRepository extends JpaRepository<ManagerNoteMailDocument,Long>{
    // Ordinary status reads never load an archived PDF.
    @Query("select d.contentHash from ManagerNoteMailDocument d where d.id = :id")
    Optional<String> findHash(@Param("id") Long reportId);
}
