package com.barstock.managersnotes.toast;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController
public class ManagersToastController {
    private final ManagersToastService service;
    ManagersToastController(ManagersToastService service){this.service=service;}

    @GetMapping("/api/general/managers-notes/toast/{location}/sales")
    public ResponseEntity<ManagersToastService.SalesView> sales(@PathVariable long location,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){
        return noStore(service.get(location,date));
    }
    @GetMapping("/api/general/managers-notes/toast/{location}/period")
    public ResponseEntity<List<ManagersToastService.SalesView>> period(@PathVariable long location,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate start){
        return noStore(service.period(location,start));
    }
    @PostMapping("/api/general/managers-notes/toast/{location}/refresh")
    public ResponseEntity<ManagersToastService.SalesView> refresh(@PathVariable long location,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){
        return noStore(service.refresh(location,date));
    }
    // /api/admin is already role-gated; the service also denies master support mode and demo.
    @GetMapping("/api/admin/managers-notes/toast/{location}")
    public ResponseEntity<ManagersToastService.ConfigView> configure(@PathVariable long location){
        return noStore(service.configuration(location));
    }
    @PutMapping("/api/admin/managers-notes/toast/{location}")
    public ResponseEntity<ManagersToastService.ConfigView> configure(@PathVariable long location,
        @RequestBody ManagersToastService.ConfigInput input){
        return noStore(service.configure(location,input));
    }
    @PostMapping("/api/admin/managers-notes/toast/{location}/confirm-empty")
    public ResponseEntity<ManagersToastService.EmptyView> confirmEmpty(@PathVariable long location,
        @RequestBody ManagersToastService.EmptyInput input){
        return noStore(service.confirmEmpty(location,input));
    }
    private static <T> ResponseEntity<T> noStore(T data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);}
}
