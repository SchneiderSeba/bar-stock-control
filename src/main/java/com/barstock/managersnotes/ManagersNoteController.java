package com.barstock.managersnotes;

import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import java.util.Map;

@RestController
@RequestMapping("/api/general/managers-notes")
public class ManagersNoteController {
    private final ManagersNoteService reports;
    public ManagersNoteController(ManagersNoteService reports){this.reports=reports;}
    @GetMapping("/managers") public ResponseEntity<?> managers(){return noStore(reports.managers());}
    @GetMapping("/locations") public ResponseEntity<?> locations(){return noStore(reports.locations());}
    @GetMapping public ResponseEntity<?> period(@RequestParam Long locationId,@RequestParam LocalDate startDate){return noStore(reports.period(locationId,startDate));}
    @GetMapping("/{locationId}/{date}") public ResponseEntity<ManagersNoteView> get(@PathVariable Long locationId,@PathVariable LocalDate date){return noStore(reports.get(locationId,date));}
    @PutMapping("/{locationId}/{date}") public ResponseEntity<ManagersNoteView> save(@PathVariable Long locationId,@PathVariable LocalDate date,@Valid @RequestBody ManagersNoteService.SaveInput input){return noStore(reports.save(locationId,date,input));}
    @PostMapping("/{locationId}/{date}/finalize") public ResponseEntity<ManagersNoteView> finalizeReport(@PathVariable Long locationId,@PathVariable LocalDate date,@Valid @RequestBody ManagersNoteService.FinalizeInput input){return noStore(reports.finalizeReport(locationId,date,input));}
    // Validation errors must not echo report notes or responsible names into client errors or framework logs.
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String,String>> invalidBody(){
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("message","Revisa los datos del informe."));
    }
    private static <T> ResponseEntity<T> noStore(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
