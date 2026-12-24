package com.barstock.repository;

import com.barstock.model.InvoicePayment;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoicePaymentRepository extends JpaRepository<InvoicePayment, Long> {
    Optional<InvoicePayment> findByInvoiceId(Long invoiceId);
}
