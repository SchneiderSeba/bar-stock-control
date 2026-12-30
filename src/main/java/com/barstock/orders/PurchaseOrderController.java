package com.barstock.orders;
import com.barstock.api.InventoryViews.InvoiceOption;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/api/purchase-orders")
public class PurchaseOrderController {
    private final PurchaseOrders orders;
    public PurchaseOrderController(PurchaseOrders orders){this.orders=orders;}
    @GetMapping("/business-date") public ResponseEntity<PurchaseOrders.BusinessDate> businessDate(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.businessDate());}
    @GetMapping("/settings") public PurchaseOrders.Settings settings(){return orders.settings();}
    @GetMapping("/catalog/{supplierId}") public List<InvoiceOption> catalog(@PathVariable Long supplierId){return orders.catalog(supplierId);}
    @GetMapping public PurchaseOrders.Page list(@RequestParam(defaultValue="0") int page){return orders.list(page);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public PurchaseOrders.Details create(@Valid @RequestBody PurchaseOrders.Input input,Principal user){return orders.create(input,user.getName());}
    @GetMapping("/{id}") public ResponseEntity<PurchaseOrders.Details> get(@PathVariable UUID id){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.get(id.toString()));}
    public record Confirm(boolean confirmed,@NotBlank String expectedRecipient){}
    @PostMapping("/{id}/send") public PurchaseOrders.Details send(@PathVariable UUID id,@Valid @RequestBody Confirm confirm,Principal user){
        return orders.send(id.toString(),confirm.confirmed(),confirm.expectedRecipient(),user.getName());
    }
    public record DeliveryLookup(@jakarta.validation.constraints.Size(max=36) String messageId){}
    @PostMapping("/{id}/delivery-status") public PurchaseOrders.Details deliveryStatus(@PathVariable UUID id,@Valid @RequestBody DeliveryLookup input,Principal user){
        return orders.refreshDelivery(id.toString(),input.messageId(),user.getName());
    }
    @GetMapping("/{id}/documents/{format:pdf|csv}") public ResponseEntity<byte[]> document(@PathVariable UUID id,@PathVariable String format){
        var doc=orders.document(id.toString(),format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(format.equals("pdf")?MediaType.APPLICATION_PDF:MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+doc.filename()+"\"")
            .body(doc.content());
    }
}
