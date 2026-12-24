package com.barstock.service;

import com.barstock.model.InvoicePayment;
import com.barstock.model.SupplierInvoice;
import com.barstock.repository.InvoicePaymentRepository;
import com.barstock.repository.InvoiceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

@Service
public class InvoiceSettlement {
    private final InvoiceRepository invoices;
    private final InvoicePaymentRepository payments;
    private final BusinessCalendar calendar;

    public InvoiceSettlement(InvoiceRepository invoices, InvoicePaymentRepository payments, BusinessCalendar calendar) {
        this.invoices = invoices;
        this.payments = payments;
        this.calendar = calendar;
    }

    public record Payment(Long id, LocalDate paymentDate, Instant recordedAt, String recordedBy,
                          SupplierInvoice.Status previousStatus, BigDecimal amount, String reference) {
        static Payment from(InvoicePayment payment) {
            return new Payment(payment.getId(), payment.getPaymentDate(), payment.getRecordedAt(),
                    payment.getRecordedBy(), payment.getPreviousStatus(), payment.getAmount(), payment.getReference());
        }
    }

    @Transactional
    public Payment settle(Long id, LocalDate date, BigDecimal expectedTotal, String reference, String actor) {
        if (date.isAfter(calendar.today())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha de pago no puede ser futura");
        }
        String normalized = reference == null || reference.isBlank() ? null : reference.trim();
        SupplierInvoice invoice = invoices.findForSettlement(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Factura no encontrada"));
        if (invoice.getTotal().compareTo(expectedTotal) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El importe no coincide con la factura");
        }
        var previous = payments.findByInvoiceId(id);
        if (previous.isPresent()) {
            InvoicePayment existing = previous.get();
            if (existing.getPaymentDate().equals(date) && Objects.equals(existing.getReference(), normalized))
                return Payment.from(existing); // Lost response: never register a second settlement.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La factura ya tiene un pago registrado");
        }
        if (invoice.getStatus() == SupplierInvoice.Status.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La factura ya figuraba como pagada, sin registro de pago");
        }
        InvoicePayment payment = payments.save(new InvoicePayment(invoice, date, calendar.now(), actor, normalized));
        invoice.setStatus(SupplierInvoice.Status.PAID);
        return Payment.from(payment);
    }
}
