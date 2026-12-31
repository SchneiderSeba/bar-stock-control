package com.barstock.repository;
import com.barstock.model.ManagerNoteMailDelivery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface ManagerNoteMailDeliveryRepository extends JpaRepository<ManagerNoteMailDelivery,String>{
    List<ManagerNoteMailDelivery> findAllByDocumentIdOrderByCreatedAtAscIdAsc(Long documentId);
    Optional<ManagerNoteMailDelivery> findByDocumentIdAndRecipient(Long documentId,String recipient);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from ManagerNoteMailDelivery d where d.id = :id")
    Optional<ManagerNoteMailDelivery> lockById(@Param("id") String id);
}
