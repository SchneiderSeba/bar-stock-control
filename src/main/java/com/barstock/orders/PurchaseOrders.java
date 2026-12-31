package com.barstock.orders;

import com.barstock.api.InventoryViews.InvoiceOption;
import com.barstock.demo.WorkspaceDataSource;
import com.barstock.model.PurchaseOrder;
import com.barstock.repository.*;
import com.barstock.service.BusinessCalendar;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;

@Service
public class PurchaseOrders {
    public record Selection(@NotNull @Positive Long productId,@NotBlank @Size(max=255) String supplierSku,
            @NotNull @DecimalMin("0.001") @Digits(integer=6,fraction=3) BigDecimal quantity,
            @DecimalMin("0") @Digits(integer=8,fraction=2) BigDecimal unitPrice) {}
    public record Input(@NotNull UUID requestId,@NotNull @Positive Long supplierId,@Positive Long locationId,@NotNull LocalDate deliveryDate,
            @Size(max=120) String customerName,@Size(max=100) String customerNumber,
            @Size(max=250) String deliveryAddress,@Size(max=60) String phone,
            @Email @Size(max=180) String replyTo,@Size(max=1000) String comment,
            @NotEmpty @Size(max=100) List<@NotNull @Valid Selection> items) {}
    public record Line(Long productId,String sku,String name,BigDecimal quantity,String unit,BigDecimal unitPrice,BigDecimal total) {}
    public record Snapshot(String number,Long supplierId,String supplierName,String recipient,LocalDate deliveryDate,
            String customerName,String customerNumber,String deliveryAddress,String phone,String replyTo,String comment,
            List<Line> lines,BigDecimal total,Long locationId) {}
    public record StoredSummary(String id,Instant createdAt,String createdBy,PurchaseOrder.Status status,String snapshot,PurchaseOrder.DeliveryStatus deliveryStatus) {}
    public record Summary(String id,Instant createdAt,String createdBy,PurchaseOrder.Status status,String number,
            String supplierName,LocalDate deliveryDate,BigDecimal total,String customerName,Long locationId,PurchaseOrder.DeliveryStatus deliveryStatus) {}
    public record Page(List<Summary> items,boolean hasNext) {}
    public record Details(String id,Instant createdAt,String createdBy,PurchaseOrder.Status status,Instant sendStartedAt,
            Instant sentAt,String sentBy,Snapshot order,String subject,String disabledReason,String sendErrorCode,
            String providerMessageId,PurchaseOrder.DeliveryStatus deliveryStatus,Instant deliveryCheckedAt,Instant deliveryAttemptedAt,
            String deliveryErrorCode,Instant deliveryReconciledAt,String deliveryReconciledBy,boolean deliveryLookupAllowed,String destinationChangedReason) {}
    public record Settings(LocalDate today,String disabledReason,String defaultReplyTo) {}
    public record BusinessDate(LocalDate today,long millisecondsUntilNextDay) {}
    private record LookupClaim(String receipt,Snapshot snapshot,Instant attemptedAt) {}
    private record SendPackage(Snapshot snapshot,String html,byte[] csv,byte[] pdf) {}
    private record Intent(Long supplierId,Long locationId,LocalDate deliveryDate,String customerNumber,
            String phone,String replyTo,String comment,List<Selection> items) {}
    // Legacy exact retries can recover stored orders but cannot create a new unregistered location.
    private record LegacyIntent(Long supplierId,LocalDate deliveryDate,String customerName,String customerNumber,
            String deliveryAddress,String phone,String replyTo,String comment,List<Selection> items) {}
    public record Document(String filename,byte[] content) {}

    @PersistenceContext private EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Autowired private com.barstock.telemetry.MyAdminTelemetry telemetry;
    private void orderEvent(String event){if(!workspace.isDemo())telemetry.event(event);}
    private final PurchaseOrderRepository orders;
    private final SupplierRepository suppliers;
    private final BarLocationRepository locations;
    private final InventoryReadRepository inventory;
    private final WorkspaceDataSource workspace;
    private final BusinessCalendar calendar;
    private final ObjectMapper json;
    private final OrderMail mail;
    private final TransactionTemplate tx;

    public PurchaseOrders(PurchaseOrderRepository orders,SupplierRepository suppliers,InventoryReadRepository inventory,
            WorkspaceDataSource workspace,BusinessCalendar calendar,ObjectMapper json,OrderMail mail,TransactionTemplate tx,BarLocationRepository locations) {
        this.orders=orders;this.suppliers=suppliers;this.locations=locations;this.inventory=inventory;this.workspace=workspace;
        this.calendar=calendar;this.json=json;this.mail=mail;this.tx=tx;
    }

    private String replyTo(){var scope=com.barstock.tenant.TenantContext.current();return workspace.isDemo()?"":scope==null?mail.defaultReplyTo():scope.replyTo();}
    private String disabledReason(){
        if(com.barstock.tenant.TenantContext.current()!=null && com.barstock.tenant.TenantContext.current().master())return "Envío deshabilitado en modo soporte.";
        return workspace.isDemo()?"Área de prueba: nunca se envían correos a proveedores.":mail.disabledReason();
    }
    public Settings settings(){return new Settings(calendar.today(),disabledReason()!=null?disabledReason():mail.availabilityReason(),replyTo());}
    // Use one instant for the date and deadline, including Dublin's 23/25-hour DST days.
    public BusinessDate businessDate(){
        var now=calendar.now();var today=now.atZone(BusinessCalendar.ZONE).toLocalDate();
        return new BusinessDate(today,Math.max(1,Duration.between(now,today.plusDays(1).atStartOfDay(BusinessCalendar.ZONE).toInstant()).toMillis()));
    }
    private void requireAvailableDate(Snapshot snapshot){
        if(snapshot.deliveryDate().isBefore(calendar.today()))throw bad("El pedido está vencido; crea otro con fecha actual.");
    }
    public List<InvoiceOption> catalog(Long supplierId){
        if(!suppliers.existsById(supplierId))throw notFound();
        return options(supplierId);
    }
    private List<InvoiceOption> options(Long supplierId){
        return Stream.concat(inventory.activeOrderOptions(supplierId).stream(),inventory.activeLegacyOrderOptions(supplierId).stream())
            .sorted(Comparator.comparing(InvoiceOption::name).thenComparing(InvoiceOption::supplierSku)).toList();
    }

    public Details create(Input input,String actor) {
        String id=input.requestId().toString();
        if(input.locationId()==null){
            var existing=orders.findById(id).orElseThrow(()->bad("Selecciona una localización registrada."));
            if(input.items().stream().anyMatch(x->x.unitPrice()==null))throw bad("Selecciona una localización registrada.");
            var legacyItems=input.items().stream().map(x->new Selection(x.productId(),x.supplierSku(),x.quantity().stripTrailingZeros(),x.unitPrice().setScale(2)))
                .sorted(Comparator.comparing(Selection::productId).thenComparing(Selection::supplierSku)).toList();
            var legacy=new LegacyIntent(input.supplierId(),input.deliveryDate(),cleanSingle(input.customerName()),cleanSingle(input.customerNumber()),
                cleanSingle(input.deliveryAddress()),cleanSingle(input.phone()),cleanSingle(input.replyTo()),cleanComment(input.comment()),legacyItems);
            return exact(existing,digest(write(legacy)),actor);
        }
        // Prices and client-supplied venue details are not part of a new purchase order.
        var normalized=input.items().stream().map(s->new Selection(s.productId(),s.supplierSku(),s.quantity().stripTrailingZeros(),null))
            .sorted(Comparator.comparing(Selection::productId).thenComparing(Selection::supplierSku)).toList();
        var intent=new Intent(input.supplierId(),input.locationId(),input.deliveryDate(),cleanSingle(input.customerNumber()),
            cleanSingle(input.phone()),cleanSingle(input.replyTo()),cleanComment(input.comment()),normalized);
        String hash=digest(write(intent));
        var created=new java.util.concurrent.atomic.AtomicBoolean();
        try {
            var result=tx.execute(ignored->{
                var old=orders.findById(id);
                if(old.isPresent())return exact(old.get(),hash,actor);
                var supplier=suppliers.lockById(intent.supplierId()).orElseThrow(PurchaseOrders::notFound);
                old=orders.findById(id);
                if(old.isPresent())return exact(old.get(),hash,actor);
                if(intent.deliveryDate().isBefore(calendar.today()))throw bad("La entrega no puede ser anterior a hoy.");
                var location=locations.lockById(intent.locationId()).orElseThrow(()->bad("La localización no está disponible."));
                // Use the configured manager address, without hardcoding it or reading it from the browser.
                String configured=replyTo();
                String replyTo=OrderMail.validEmail(configured)?configured:intent.replyTo();
                if(!OrderMail.validEmail(replyTo))throw bad("Revisa el email de contacto del Bar Manager.");
                if(!OrderMail.validEmail(supplier.getEmail()))throw bad("Configura un email válido para este proveedor antes de crear el pedido.");
                var catalog=options(intent.supplierId());
                var used=new HashSet<String>();
                var lines=new ArrayList<Line>();
                for(var item:intent.items()){
                    if(!used.add(item.productId()+"\u0000"+item.supplierSku()))throw bad("No repitas la misma oferta del proveedor.");
                    var offer=catalog.stream().filter(o->o.productId().equals(item.productId())&&o.supplierSku().equals(item.supplierSku()))
                        .findFirst().orElseThrow(()->bad("Uno de los SKU ya no está disponible para este proveedor."));
                    if(Set.of("keg","bottle","unit","each","can","pack","box").contains(offer.unit().toLowerCase(Locale.ROOT))&&item.quantity().scale()>0)
                        throw bad("Este artículo requiere unidades enteras: "+offer.supplierSku());
                    String unit=offer.unit();
                    if("keg".equalsIgnoreCase(unit)){
                        if(offer.kegSizeLitres()==null||offer.kegSizeLitres()<=0)throw bad("Configura la capacidad del barril antes de comprarlo.");
                        unit+=" ("+offer.kegSizeLitres()+" L)";
                    }
                    lines.add(new Line(offer.productId(),offer.supplierSku(),offer.name(),item.quantity(),unit,null,null));
                }
                var snapshot=new Snapshot(location.reserveOrderNumber(),supplier.getId(),supplier.getName(),supplier.getEmail(),intent.deliveryDate(),
                    location.getName(),intent.customerNumber(),location.getAddress(),intent.phone(),replyTo,intent.comment(),List.copyOf(lines),null,location.getId());
                var documents=OrderDocuments.create(snapshot);
                var saved=new PurchaseOrder(id,hash,actor,calendar.now(),write(snapshot),documents.html(),
                    documents.csv(),Base64.getEncoder().encodeToString(documents.pdf()));
                entityManager.persist(saved);
                entityManager.flush();
                created.set(true);
                return details(saved);
            });
            // Count only a new committed production order, never an idempotent retry.
            if(created.get())orderEvent("orders_created");
            return result;
        } catch(DataIntegrityViolationException | jakarta.persistence.PersistenceException ex) {
            // A concurrent request with the same UUID may target another supplier. Never replace its snapshot.
            return orders.findById(id).map(saved->exact(saved,hash,actor))
                .orElseThrow(()->new ResponseStatusException(HttpStatus.CONFLICT,"No se pudo reservar el identificador de pedido."));
        }
    }

    public Details get(String id){
        var o=find(id);var snapshot=read(o.getSnapshot());var destination=destinationReason(o,snapshot);
        String unavailable=disabledReason();
        if(o.getStatus()==PurchaseOrder.Status.DRAFT&&destination==null&&unavailable==null)unavailable=mail.availabilityReason();
        return details(o,snapshot,unavailable,destination);
    }
    public Page list(int page){
        if(page<0||page>100000)throw bad("Página inválida.");
        var slice=orders.recent(PageRequest.of(page,25));
        return new Page(slice.getContent().stream().map(x->{var s=read(x.snapshot());
            return new Summary(x.id(),x.createdAt(),x.createdBy(),x.status(),s.number(),s.supplierName(),s.deliveryDate(),s.total(),s.customerName(),s.locationId(),x.deliveryStatus());}).toList(),slice.hasNext());
    }
    public Document document(String id,String format) {
        var o=find(id);
        var content=switch(format){case "csv"->o.getCsv().getBytes(StandardCharsets.UTF_8);case "pdf"->Base64.getDecoder().decode(o.getPdf());default->throw notFound();};
        return new Document(read(o.getSnapshot()).number()+"-order."+format,content);
    }

    // The durable claim is committed BEFORE SMTP. There is deliberately no automatic retry
    // after a claim: SMTP may have accepted the message even if the response or JVM is lost.
    public Details send(String id,boolean confirmed,String expectedRecipient,String actor) {
        if(!confirmed)throw bad("Confirma el destinatario y los documentos antes del envío.");
        // No network access while holding a database lock. Existing sends remain immutable.
        var existing=find(id);
        if(!Objects.equals(expectedRecipient,read(existing.getSnapshot()).recipient()))throw bad("El destinatario no coincide con la vista previa.");
        if(existing.getStatus()!=PurchaseOrder.Status.DRAFT)return get(id);
        requireAvailableDate(read(existing.getSnapshot()));
        requireCurrentDestination(read(existing.getSnapshot()),false);
        if(!workspace.isDemo() && disabledReason()==null){
            String unavailable=mail.availabilityReason();
            if(unavailable!=null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,unavailable);
        }
        var pkg=tx.execute(ignored->{
            var o=orders.lockById(id).orElseThrow(PurchaseOrders::notFound);
            var s=read(o.getSnapshot());
            if(!Objects.equals(expectedRecipient,s.recipient()))throw bad("El destinatario no coincide con la vista previa.");
            if(o.getStatus()!=PurchaseOrder.Status.DRAFT)return null;
            var disabled=disabledReason();
            if(disabled!=null)throw new ResponseStatusException(HttpStatus.CONFLICT,disabled);
            requireAvailableDate(s);
            // The supplier and location locks serialize edits up to the durable send claim.
            // Never make an external request while holding these locks.
            requireCurrentDestination(s,true);
            if(!OrderMail.validEmail(s.recipient()))throw bad("Email de proveedor inválido.");
            o.beginSend(actor,calendar.now());
            return new SendPackage(s,o.getHtml(),o.getCsv().getBytes(StandardCharsets.UTF_8),Base64.getDecoder().decode(o.getPdf()));
        });
        if(pkg==null)return get(id);
        boolean notAttempted=false;
        String receipt=null,error=null;
        try {receipt=mail.send(pkg.snapshot(),pkg.html(),pkg.csv(),pkg.pdf());if(!OrderMail.validReceipt(receipt)){receipt=null;error="transport_uncertain";}}
        catch(OrderMail.SendFailure ex){error=ex.code();notAttempted=ex.notAttempted();}
        catch(Exception ex){error="transport_uncertain";}
        final boolean safe=notAttempted;final String code=error, acceptedReceipt=receipt;
        var transition=new java.util.concurrent.atomic.AtomicBoolean();
        var result=tx.execute(ignored->{
            var o=orders.lockById(id).orElseThrow(PurchaseOrders::notFound);
            if(o.getStatus()!=PurchaseOrder.Status.SENDING)return details(o);
            transition.set(true);
            if(safe)o.rejectBeforeSend(code);
            else o.finishSend(acceptedReceipt,calendar.now(),code);
            return details(o);
        });
        // SENT denotes provider acceptance, not delivery. A failed/uncertain attempt is counted separately.
        if(transition.get())orderEvent(result.status()==PurchaseOrder.Status.SENT?"orders_sent":"orders_failed");
        return result;
    }
    // A user-triggered, read-only provider lookup: no retry sends, no client-selected unrelated receipt.
    private boolean deliveryLookupAllowed(){return !workspace.isDemo()&&
        (com.barstock.tenant.TenantContext.current()==null||!com.barstock.tenant.TenantContext.current().master())&&mail.lookupDisabledReason()==null;}
    public Details refreshDelivery(String id,String proposedReceipt,String actor){
        if(!deliveryLookupAllowed())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Consulta de entrega no disponible en este modo.");
        if(proposedReceipt!=null&&!OrderMail.validReceipt(proposedReceipt))throw bad("Introduce un identificador de correo Resend válido.");
        final String proposal=proposedReceipt==null?null:proposedReceipt.toLowerCase(Locale.ROOT);
        var claim=tx.execute(ignored->{
            var o=orders.lockById(id).orElseThrow(PurchaseOrders::notFound);Instant now=calendar.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
            if(o.getStatus()==PurchaseOrder.Status.DRAFT)throw bad("No se ha intentado enviar este pedido.");
            if(o.getStatus()==PurchaseOrder.Status.SENDING&&(o.getSendStartedAt()==null||now.isBefore(o.getSendStartedAt().plusSeconds(60))))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"El envío aún puede estar en curso. Espera al menos un minuto.");
            String receipt=o.getProviderMessageId();
            if(receipt!=null&&proposal!=null&&!receipt.equals(proposal))throw bad("El pedido ya tiene otra referencia de correo.");
            if(receipt==null){if(proposal==null)throw bad("Se requiere la referencia de Resend a verificar.");receipt=proposal;}
            if(o.getDeliveryAttemptedAt()!=null&&now.isBefore(o.getDeliveryAttemptedAt().plusSeconds(60)))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Espera un minuto entre consultas de entrega.");
            o.beginDeliveryCheck(now);return new LookupClaim(receipt,read(o.getSnapshot()),now);
        });
        PurchaseOrder.DeliveryStatus result=null;String error=null;
        try{result=mail.lookup(claim.receipt(),claim.snapshot());if(result==null)error="lookup_unavailable";}
        catch(OrderMail.LookupFailure ex){error=ex.code();}
        catch(Exception ex){error="lookup_unavailable";}
        final var checked=result;final var failure=error;
        var delivered=new java.util.concurrent.atomic.AtomicBoolean();
        var reconciledSent=new java.util.concurrent.atomic.AtomicBoolean();
        try{var details=tx.execute(ignored->{
            var o=orders.lockById(id).orElseThrow(PurchaseOrders::notFound);
            // Ignore late acknowledgments of superseded queries or a different receipt.
            if(o.getStatus()==PurchaseOrder.Status.DRAFT||!Objects.equals(o.getDeliveryAttemptedAt(),claim.attemptedAt())||
               (o.getProviderMessageId()!=null&&!o.getProviderMessageId().equals(claim.receipt())))return details(o);
            if(checked==null)o.deliveryCheckFailed(failure);
            else {
                delivered.set(checked==PurchaseOrder.DeliveryStatus.DELIVERED&&o.getDeliveryStatus()!=checked);
                var before=o.getStatus();o.observeDelivery(claim.receipt(),checked,calendar.now(),actor);
                reconciledSent.set(before!=PurchaseOrder.Status.SENT&&o.getStatus()==PurchaseOrder.Status.SENT);
            }
            return details(o);
        });if(delivered.get())orderEvent("orders_delivered");if(reconciledSent.get())orderEvent("orders_sent");return details;}catch(DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"No se pudo asociar la referencia de correo.");}
    }
    private PurchaseOrder find(String id){return orders.findById(id).orElseThrow(PurchaseOrders::notFound);}
    private Details exact(PurchaseOrder order,String hash,String actor){
        if(!order.getCreatedBy().equals(actor)||!order.getRequestHash().equals(hash))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"El identificador corresponde a otro pedido.");
        return details(order);
    }
    private String currentDestinationConflict(Snapshot s,boolean lock){
        var supplier=(lock?suppliers.lockById(s.supplierId()):suppliers.findById(s.supplierId())).orElse(null);
        if(supplier==null||!OrderMail.validEmail(supplier.getEmail()))
            return "El proveedor ya no está disponible o no tiene un email válido. Duplica el pedido y revisa el proveedor actual.";
        if(!Objects.equals(s.recipient(),supplier.getEmail()))
            return "Cambió el email del proveedor. Duplica el pedido y revisa el destinatario actual.";
        if(s.locationId()==null)return "El pedido no tiene un local registrado verificable. Duplica el pedido y selecciona un local.";
        var location=(lock?locations.lockById(s.locationId()):locations.findById(s.locationId())).orElse(null);
        if(location==null)return "El local ya no está disponible. Duplica el pedido y selecciona un local actual.";
        if(!Objects.equals(s.customerName(),location.getName())||!Objects.equals(s.deliveryAddress(),location.getAddress()))
            return "Cambió el nombre o la dirección del local. Duplica el pedido y revisa los datos actuales.";
        return null;
    }
    private void requireCurrentDestination(Snapshot s,boolean lock){
        String conflict=currentDestinationConflict(s,lock);
        if(conflict!=null)throw new ResponseStatusException(HttpStatus.CONFLICT,conflict);
    }
    private String destinationReason(PurchaseOrder order,Snapshot s){
        return order.getStatus()==PurchaseOrder.Status.DRAFT?currentDestinationConflict(s,false):null;
    }
    private Details details(PurchaseOrder o){
        var s=read(o.getSnapshot());
        return details(o,s,disabledReason(),destinationReason(o,s));
    }
    private Details details(PurchaseOrder o,Snapshot s,String unavailable,String destination){
        return new Details(o.getId(),o.getCreatedAt(),o.getCreatedBy(),o.getStatus(),o.getSendStartedAt(),o.getSentAt(),o.getSentBy(),s,
            "New order from "+s.customerName()+" (Order #"+s.number()+")",unavailable,o.getSendErrorCode(),o.getProviderMessageId(),o.getDeliveryStatus(),o.getDeliveryCheckedAt(),o.getDeliveryAttemptedAt(),
            o.getDeliveryErrorCode(),o.getDeliveryReconciledAt(),o.getDeliveryReconciledBy(),deliveryLookupAllowed(),destination);
    }
    private String write(Object o){try{return json.writeValueAsString(o);}catch(Exception ex){throw new IllegalStateException("Cannot serialize order snapshot",ex);}}
    private Snapshot read(String text){try{return json.readValue(text,Snapshot.class);}catch(Exception ex){throw new IllegalStateException("Invalid stored order snapshot",ex);}}
    private static String digest(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception ex){throw new IllegalStateException(ex);}}
    private static String cleanSingle(String value){
        if(value==null)return "";
        String result=value.strip();
        if(result.codePoints().anyMatch(Character::isISOControl))throw bad("No se permiten caracteres de control en datos de contacto.");
        return result;
    }
    private static String cleanComment(String value){
        if(value==null)return "";
        var result=value.strip().replace("\r\n","\n").replace('\r','\n');
        if(result.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'))throw bad("Comentario inválido.");
        return result;
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static ResponseStatusException notFound(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Pedido o proveedor no encontrado.");}
}
