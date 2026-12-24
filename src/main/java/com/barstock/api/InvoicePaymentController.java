package com.barstock.api;

import com.barstock.service.InvoiceSettlement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/invoices")
public class InvoicePaymentController {
    private final InvoiceSettlement settlement;

    public InvoicePaymentController(InvoiceSettlement settlement) { this.settlement = settlement; }

    public record Input(@NotNull LocalDate paymentDate,
                        @NotNull @DecimalMin("0") @Digits(integer=12, fraction=2) BigDecimal expectedTotal,
                        @Size(max=255) String reference,
                        @AssertTrue boolean confirmed) {}

    @PostMapping("/{id}/payment")
    public InvoiceSettlement.Payment register(@PathVariable Long id, @Valid @RequestBody Input input,
                                               Principal principal) {
        return settlement.settle(id, input.paymentDate(), input.expectedTotal(), input.reference(), principal.getName());
    }
}
