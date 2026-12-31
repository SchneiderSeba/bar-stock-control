package com.barstock.managersnotes.mail;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.managersnotes.ManagersNoteService;
import com.barstock.managersnotes.toast.ManagersToastService;
import com.barstock.model.*;
import com.barstock.model.PurchaseOrder.DeliveryStatus;
import com.barstock.orders.OrderMail;
import com.barstock.repository.*;
import com.barstock.service.BusinessCalendar;
import com.barstock.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.barstock.managersnotes.mail.ManagersNoteDocuments.*;
import static com.barstock.model.ManagerNoteMailDelivery.Status.*;

@Service
public class ManagersNotesMailService {
    private static final int MAX_RECIPIENTS=10, MAX_DISTINCT_PER_REPORT=20;
    private final ManagersNoteService reports;
    private final ManagersToastService sales;
    private final BarLocationRepository locations;
    private final ManagerNoteMailConfigRepository configs;
    private final ManagerNoteMailDocumentRepository docs;
    private final ManagerNoteMailDeliveryRepository deliveries;
    private final WorkspaceDataSource workspace;
    private final BusinessCalendar calendar;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final OrderMail mail;
    private final JdbcTemplate db;
    public ManagersNotesMailService(ManagersNoteService reports,ManagersToastService sales,BarLocationRepository locations,
        ManagerNoteMailConfigRepository configs,ManagerNoteMailDocumentRepository docs,ManagerNoteMailDeliveryRepository deliveries,
        WorkspaceDataSource workspace,BusinessCalendar calendar,TransactionTemplate tx,ObjectMapper json,OrderMail mail,JdbcTemplate db){
        this.reports=reports;this.sales=sales;this.locations=locations;this.configs=configs;this.docs=docs;this.deliveries=deliveries;
        this.workspace=workspace;this.calendar=calendar;this.tx=tx;this.json=json;this.mail=mail;this.db=db;
    }

    public record Delivery(String id,String recipient,String subject,String status,String sendErrorCode,Instant sendStartedAt,
                           Instant sentAt,String sentBy,String providerMessageId,String deliveryStatus,Instant deliveryCheckedAt,
                           Instant deliveryAttemptedAt,String deliveryErrorCode){}
    public record Panel(Long reportId,long reportRevision,String reportState,String salesState,String fingerprint,
                        String filename,String subject,boolean pdfAvailable,boolean canManage,boolean canSend,
                        String sendDisabledReason,boolean deliveryLookupAllowed,long configRevision,List<String> recipients,
                        List<Delivery> deliveries){}
    public record Document(String filename,byte[] content){}
    public record Confirm(boolean confirmed,Long reportId,long reportRevision,long configRevision,String fingerprint,String recipient){}
    private record SendPackage(String id,String recipient,String location,LocalDate date,byte[] pdf,Presentation presentation){}
    private record Claim(SendPackage payload,Delivery known,boolean modern){}
    private record LookupClaim(String id,String receipt,String recipient,String subject,Instant attempt){}

    private static ResponseStatusException bad(String reason){return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);}
    private static ResponseStatusException conflict(String reason){return new ResponseStatusException(HttpStatus.CONFLICT,reason);}
    private static ResponseStatusException notFound(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Informe o localización no disponible.");}
    private static boolean admin(){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        return auth!=null&&auth.isAuthenticated()&&auth.getAuthorities().stream()
            .anyMatch(a->Set.of("ROLE_ADMIN","ROLE_COMPANY_ADMIN").contains(a.getAuthority()));
    }
    private boolean canManage(){
        var scope=TenantContext.current();
        return admin()&&!workspace.isDemo()&&(scope==null||!scope.master());
    }
    private void requireManage(){
        if(!canManage())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"El envío y la configuración están reservados a administradores de la empresa en el área real.");
    }
    private void requireActiveCompany(){
        var scope=TenantContext.current();
        if(scope!=null&&!Boolean.TRUE.equals(db.queryForObject("SELECT active FROM public.companies WHERE id=?",Boolean.class,scope.companyId())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"La empresa no está activa.");
    }
    private void lockLocation(Long id){
        if(id==null||id<1)throw bad("Localización inválida.");
        locations.lockById(id).orElseThrow(ManagersNotesMailService::notFound);
    }
    private Snapshot snapshot(Long locationId,LocalDate date){
        var report=reports.get(locationId,date); // Resolves tenant-scoped location even for unsaved report.
        var v=sales.get(locationId,date);
        return new Snapshot(report,new Sales(v.state(),v.todayFood(),v.todayTotal(),v.priorFood(),v.priorTotal(),
            v.priorDate()==null?date.minusWeeks(52):v.priorDate(),v.updatedAt(),v.pendingChecks(),v.carriedChecks(),
            v.missingChecks(),v.duplicateChecks(),v.historicalPending(),v.unknownCategories(),v.approvedEmpty(),v.approvedPriorEmpty()));
    }
    private String versionedHash(Snapshot data,int version){
        try{
            byte[] snapshot=json.writeValueAsBytes(data);
            var digest=MessageDigest.getInstance("SHA-256");
            if(version==2)digest.update("managers-pdf-v2:".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(version==3)digest.update("managers-report-v3:".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(snapshot));
        }catch(Exception ex){throw new IllegalStateException("Cannot hash Managers Notes snapshot",ex);}
    }
    private String fingerprint(Snapshot data,Optional<String> archivedHash){
        // Archived v1/v2 hashes keep their exact attachment and legacy email body. New
        // unclaimed reports version both rendering surfaces; old previews cannot authorize them.
        if(archivedHash.isPresent()){
            for(int version=1;version<=2;version++){
                String old=versionedHash(data,version);
                if(archivedHash.get().equals(old))return old;
            }
        }
        return versionedHash(data,3);
    }
    private static boolean validRecipient(String value){
        return OrderMail.validEmail(value)&&value.substring(value.lastIndexOf('@')+1).contains(".")&&
            value.codePoints().noneMatch(c->Character.isWhitespace(c)||c=='"'||c=='\\'||"<>(),;".indexOf(c)>=0);
    }
    private static String safeCode(String failure){
        return failure!=null&&failure.matches("[a-z_]{1,40}")?failure:"transport_uncertain";
    }
    private static Delivery view(ManagerNoteMailDelivery d){
        return new Delivery(d.getId(),d.getRecipient(),d.getSubject(),d.getStatus().name(),d.getSendErrorCode(),
            d.getSendStartedAt(),d.getSentAt(),d.getSentBy(),d.getProviderMessageId(),
            d.getDeliveryStatus()==null?null:d.getDeliveryStatus().name(),d.getDeliveryCheckedAt(),d.getDeliveryAttemptedAt(),d.getDeliveryErrorCode());
    }
    private static boolean finalSales(Sales s){
        return "FINAL".equals(s.state())&&s.todayFood()!=null&&s.todayTotal()!=null&&s.priorFood()!=null&&s.priorTotal()!=null;
    }
    private String disabled(Snapshot data,Optional<String> saved, String hash,List<String> recipients){
        if(!canManage())return "El envío requiere un administrador de la empresa y un área real.";
        if(data.report().id()==null||!"FINALIZED".equals(data.report().state()))return "Finaliza el informe antes de enviar.";
        if(!finalSales(data.sales()))return "Las ventas finales de Toast aún no están disponibles.";
        if(saved.isPresent()&&!saved.get().equals(hash))return "Existe un PDF enviado de una versión distinta. Requiere revisión; no se enviará automáticamente.";
        if(recipients.isEmpty())return "Configura al menos un destinatario para este local.";
        return mail.reportDisabledReason();
    }
    @Transactional(readOnly=true)
    public Panel get(Long locationId,LocalDate date){
        var data=snapshot(locationId,date);
        var report=data.report();boolean manager=canManage();
        var saved=report.id()==null?Optional.<String>empty():docs.findHash(report.id());
        String hash=fingerprint(data,saved);
        var config=manager?configs.findById(locationId):Optional.<ManagerNoteMailConfig>empty();
        List<String> recipients=config.map(ManagerNoteMailConfig::recipients).orElse(List.of());
        var history=manager&&report.id()!=null?deliveries.findAllByDocumentIdOrderByCreatedAtAscIdAsc(report.id())
            .stream().map(ManagersNotesMailService::view).toList():List.<Delivery>of();
        String reason=disabled(data,saved,hash,recipients);
        return new Panel(report.id(),report.revision(),report.state(),data.sales().state(),hash,filename(date),
            subjectPreview(report.locationName(),date),report.id()!=null,manager,reason==null,reason,
            manager&&mail.lookupDisabledReason()==null,config.map(ManagerNoteMailConfig::getRevision).orElse(0L),recipients,history);
    }
    public Panel configure(Long location,LocalDate day,long expectedRevision,List<String> addresses,String actor){
        requireManage();
        snapshot(location,day); // Verify selected location/date before any side-effect.
        if(expectedRevision<0)throw bad("Revisión inválida.");
        if(addresses==null||addresses.size()>MAX_RECIPIENTS)throw bad("Se admiten hasta diez destinatarios por local.");
        var normalized=new TreeSet<String>();
        for(String address:addresses){
            String value=address==null?"":address.strip().toLowerCase(Locale.ROOT);
            if(!validRecipient(value))throw bad("Introduce direcciones de correo válidas y separadas.");
            if(!normalized.add(value))throw bad("Destinatario duplicado.");
        }
        List<String> valid=List.copyOf(normalized);
        tx.executeWithoutResult(status->{
            requireActiveCompany();lockLocation(location);
            var row=configs.findById(location).orElseGet(()->new ManagerNoteMailConfig(location));
            if(row.getRevision()!=expectedRevision){
                if(row.getRevision()==expectedRevision+1&&row.recipients().equals(valid))return;
                throw conflict("La lista cambió. Actualiza el estado antes de guardar.");
            }
            if(!row.recipients().equals(valid)){
                row.edit(valid,actor,calendar.now());configs.saveAndFlush(row);
            }
        });
        return get(location,day);
    }
    @Transactional(readOnly=true)
    public Document document(Long location,LocalDate day,String expectedFingerprint){
        var data=snapshot(location,day);var report=data.report();
        if(report.id()==null)throw conflict("Guarda el informe antes de descargar el PDF.");
        var stored=docs.findById(report.id());
        String hash=fingerprint(data,stored.map(ManagerNoteMailDocument::getContentHash));
        if(expectedFingerprint!=null&&!hash.equals(expectedFingerprint))
            throw conflict("El informe o las ventas cambiaron desde la vista previa.");
        // After the first claim, download the exact immutable attachment whenever the data still match.
        byte[] content=stored.isPresent()&&stored.get().getContentHash().equals(hash)
            ?stored.get().content():create(data);
        return new Document(filename(day),content);
    }
    public Delivery send(Long location,LocalDate day,Confirm input,String actor){
        requireManage();
        if(input==null||!input.confirmed())throw bad("Confirma el destinatario y el PDF antes de enviar.");
        if(!validRecipient(input.recipient())||!input.recipient().equals(input.recipient().toLowerCase(Locale.ROOT)))
            throw bad("El destinatario de este informe no es válido.");
        // Pure read first. Existing claims are returned even when a client lost the response.
        var prior=tx.execute(status->{
            var data=snapshot(location,day);var report=data.report();requireIdentity(report.id(),report.revision(),input);
            var old=deliveries.findByDocumentIdAndRecipient(report.id(),input.recipient());
            if(old.isPresent()&&old.get().getStatus()!=READY)return new Claim(null,view(old.get()),false);
            validateSend(data,input);
            return new Claim(null,null,versionedHash(data,3).equals(input.fingerprint()));
        });
        if(prior.known()!=null)return prior.known();
        String unavailable=prior.modern()?mail.reportAvailabilityReasonV3():mail.reportAvailabilityReason();
        if(unavailable!=null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,unavailable);

        // Reserve the immutable document and delivery in a committed, tenant-scoped transaction before any network call.
        var claim=tx.execute(status->{
            requireManage();requireActiveCompany();lockLocation(location);
            var data=snapshot(location,day);var report=data.report();requireIdentity(report.id(),report.revision(),input);
            var old=deliveries.findByDocumentIdAndRecipient(report.id(),input.recipient());
            if(old.isPresent()&&old.get().getStatus()!=READY)return new Claim(null,view(old.get()),false);
            validateSend(data,input);
            var document=docs.findById(report.id()).orElseGet(()->docs.saveAndFlush(new ManagerNoteMailDocument(
                report.id(),report.locationId(),report.locationName(),report.date(),report.revision(),fingerprint(data,Optional.empty()),create(data),calendar.now())));
            ManagerNoteMailDelivery row;
            if(old.isPresent())row=deliveries.lockById(old.get().getId()).orElseThrow(ManagersNotesMailService::notFound);
            else {
                if(deliveries.findAllByDocumentIdOrderByCreatedAtAscIdAsc(report.id()).size()>=MAX_DISTINCT_PER_REPORT)
                    throw conflict("Se alcanzó el límite de destinatarios históricos de este informe.");
                String id=UUID.randomUUID().toString();
                row=new ManagerNoteMailDelivery(id,report.id(),input.recipient(),subject(document.getLocationName(),day,id),calendar.now());
            }
            if(row.getStatus()!=READY)return new Claim(null,view(row),false);
            row.beginSend(actor,calendar.now());deliveries.saveAndFlush(row);
            boolean modern=versionedHash(data,3).equals(document.getContentHash());
            return new Claim(new SendPackage(row.getId(),row.getRecipient(),document.getLocationName(),document.getReportDate(),
                document.content(),modern?present(data):null),null,modern);
        });
        if(claim.known()!=null)return claim.known();
        var p=claim.payload();
        String receipt=null,error=null;boolean safe=false;
        try{
            receipt=p.presentation()==null?mail.sendManagersReport(p.id(),p.recipient(),p.location(),p.date(),p.pdf()):
                mail.sendManagersReportV3(p.id(),p.recipient(),p.location(),p.date(),p.pdf(),p.presentation());
            if(!OrderMail.validReceipt(receipt)){receipt=null;error="transport_uncertain";}
            else receipt=receipt.toLowerCase(Locale.ROOT);
        }catch(OrderMail.SendFailure e){safe=e.notAttempted();error=safeCode(e.code());}
        catch(Exception e){error="transport_uncertain";}
        final String accepted=receipt,code=error;final boolean retryable=safe;
        return tx.execute(status->{
            var row=deliveries.lockById(p.id()).orElseThrow(ManagersNotesMailService::notFound);
            if(row.getStatus()==SENDING)row.finishSend(accepted,calendar.now(),code,retryable);
            return view(row);
        });
    }
    private static void requireIdentity(Long id,long revision,Confirm input){
        if(id==null||!id.equals(input.reportId())||revision!=input.reportRevision())
            throw conflict("La revisión del informe cambió. Vuelve a abrir la vista previa.");
    }
    private void validateSend(Snapshot data,Confirm input){
        var saved=docs.findHash(data.report().id());
        String hash=fingerprint(data,saved);
        if(!hash.equals(input.fingerprint()))throw conflict("El informe o las ventas cambiaron. Abre otra vez el PDF.");
        var cfg=configs.findById(data.report().locationId()).orElseThrow(()->conflict("Configura destinatarios para el local."));
        if(cfg.getRevision()!=input.configRevision()||!cfg.recipients().contains(input.recipient()))
            throw conflict("La configuración de destinatarios cambió. Revisa antes de enviar.");
        String disabled=disabled(data,saved,hash,cfg.recipients());
        if(disabled!=null)throw conflict(disabled);
    }

    public Delivery refreshDelivery(Long location,LocalDate day,String id,String proposed,String actor){
        requireManage();
        if(mail.lookupDisabledReason()!=null)throw conflict("La consulta del servicio de correo no está configurada.");
        if(proposed!=null&&!OrderMail.validReceipt(proposed))throw bad("Introduce una referencia de Resend válida.");
        if(!OrderMail.validReceipt(id))throw notFound();
        final String candidate=proposed==null?null:proposed.toLowerCase(Locale.ROOT);
        var claim=tx.execute(status->{
            requireActiveCompany();var report=reports.get(location,day);
            var row=deliveries.lockById(id).orElseThrow(ManagersNotesMailService::notFound);
            if(!Objects.equals(report.id(),row.getDocumentId()))throw notFound();
            Instant now=calendar.now().truncatedTo(ChronoUnit.MILLIS);
            if(row.getStatus()==READY)throw conflict("Este destinatario todavía no se ha enviado.");
            if(row.getStatus()==SENDING&&(row.getSendStartedAt()==null||now.isBefore(row.getSendStartedAt().plusSeconds(60))))
                throw conflict("El envío aún puede estar en curso. Espera al menos un minuto.");
            String receipt=row.getProviderMessageId();
            if(receipt!=null&&candidate!=null&&!receipt.equals(candidate))throw conflict("Ya hay una referencia diferente.");
            if(receipt==null){if(candidate==null)throw bad("Introduce la referencia de Resend a verificar.");receipt=candidate;}
            if(row.getDeliveryAttemptedAt()!=null&&now.isBefore(row.getDeliveryAttemptedAt().plusSeconds(60)))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Espera un minuto entre consultas.");
            row.beginLookup(now);return new LookupClaim(id,receipt,row.getRecipient(),row.getSubject(),now);
        });
        DeliveryStatus observed=null;String error=null;
        try{observed=mail.lookupManagersReport(claim.receipt(),claim.recipient(),claim.subject());if(observed==null)error="lookup_unavailable";}
        catch(OrderMail.LookupFailure e){error=safeCode(e.code());}
        catch(Exception e){error="lookup_unavailable";}
        final var value=observed;final var failure=error;
        try{return tx.execute(status->{
            var row=deliveries.lockById(id).orElseThrow(ManagersNotesMailService::notFound);
            if(!Objects.equals(claim.attempt(),row.getDeliveryAttemptedAt())||
                (row.getProviderMessageId()!=null&&!claim.receipt().equals(row.getProviderMessageId())))return view(row);
            if(value==null)row.lookupFailed(failure);
            else row.observeDelivery(claim.receipt(),value,calendar.now(),actor);
            return view(row);
        });}catch(DataIntegrityViolationException e){throw conflict("No se pudo asociar la referencia de correo.");}
    }
}
