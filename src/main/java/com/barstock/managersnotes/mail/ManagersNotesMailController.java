package com.barstock.managersnotes.mail;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/general/managers-notes/{locationId}/{date}/mail")
public class ManagersNotesMailController {
    private final ManagersNotesMailService service;
    public ManagersNotesMailController(ManagersNotesMailService service){this.service=service;}
    public record Config(@NotNull @PositiveOrZero Long revision,@NotNull @Size(max=10) List<@NotBlank @Size(max=180) String> recipients){}
    public record Send(@NotNull Boolean confirmed,@NotNull @Positive Long reportId,@NotNull @Positive Long reportRevision,
                       @NotNull @PositiveOrZero Long configRevision,@NotBlank @Pattern(regexp="[a-f0-9]{64}") String fingerprint,
                       @NotBlank @Size(max=180) String recipient){}
    public record Lookup(@Size(max=36) String messageId){}
    @GetMapping public ResponseEntity<?> get(@PathVariable Long locationId,@PathVariable LocalDate date){return noStore(service.get(locationId,date));}
    @PutMapping("/recipients") public ResponseEntity<?> configure(@PathVariable Long locationId,@PathVariable LocalDate date,
        @Valid @RequestBody Config input,Principal user){return noStore(service.configure(locationId,date,input.revision(),input.recipients(),user.getName()));}
    @GetMapping("/pdf") public ResponseEntity<byte[]> pdf(@PathVariable Long locationId,@PathVariable LocalDate date,
        @RequestParam(required=false) @Size(max=64) String fingerprint){
        var doc=service.document(locationId,date,fingerprint);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION,"inline; filename=\""+doc.filename()+"\"")
            .header("X-Content-Type-Options","nosniff").body(doc.content());
    }
    @PostMapping("/send") public ResponseEntity<?> send(@PathVariable Long locationId,@PathVariable LocalDate date,
        @Valid @RequestBody Send input,Principal user){
        return noStore(service.send(locationId,date,new ManagersNotesMailService.Confirm(input.confirmed(),input.reportId(),input.reportRevision(),
            input.configRevision(),input.fingerprint(),input.recipient()),user.getName()));
    }
    @PostMapping("/deliveries/{id}/status") public ResponseEntity<?> delivery(@PathVariable Long locationId,@PathVariable LocalDate date,
        @PathVariable String id,@Valid @RequestBody Lookup input,Principal user){
        return noStore(service.refreshDelivery(locationId,date,id,input.messageId(),user.getName()));
    }
    private static <T> ResponseEntity<T> noStore(T x){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(x);}
}
