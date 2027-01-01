package com.barstock.api;

import com.barstock.tenant.EmployeeAccounts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class EmployeeAccountController {
    private final EmployeeAccounts accounts;
    public EmployeeAccountController(EmployeeAccounts accounts){this.accounts=accounts;}
    public record Setup(@NotNull @Positive Long accountId,@NotBlank @Size(max=80) String username,
                        @NotBlank @Size(min=12,max=72) String temporaryPassword,@NotNull Boolean active,
                        @NotBlank @Size(min=5,max=250) String reason){
        @Override public String toString(){return "[employee setup]";}
    }
    public record Email(@NotNull @Positive Long accountId,@NotBlank @Size(max=180) String expectedLogin,
                        @Size(max=180) String expectedContactEmail,@NotNull Boolean expectedPlaceholder,
                        @NotNull Boolean expectedManagementEligible,@NotNull Boolean expectedEmployeeActive,
                        @NotBlank @Size(max=180) String email,Boolean active,
                        @NotNull @AssertTrue Boolean confirmed,@NotBlank @Size(min=5,max=250) String reason){}
    public record Link(@NotNull @Positive Long accountId,@NotNull @Positive Long candidateId,@NotBlank @Size(min=5,max=250) String reason){}
    public record Role(@NotNull @Positive Long accountId,@NotBlank @Pattern(regexp="EMPLOYEE|COMPANY_ADMIN") String role,@NotBlank @Size(min=5,max=250) String reason){}
    @GetMapping("/api/employee/me") public ResponseEntity<?> own(){return noStore(accounts.self());}
    @GetMapping("/api/admin/employees/{id}/account") public ResponseEntity<?> get(@PathVariable long id){return noStore(accounts.get(id));}
    @PutMapping("/api/admin/employees/{id}/account/setup") public ResponseEntity<?> setup(@PathVariable long id,@Valid @RequestBody Setup input){return noStore(accounts.setup(id,input.accountId(),input.username(),input.temporaryPassword(),input.active(),input.reason()));}
    @PutMapping("/api/admin/employees/{id}/account/email") public ResponseEntity<?> email(@PathVariable long id,@Valid @RequestBody Email input){
        return noStore(accounts.changeEmail(id,input.accountId(),input.expectedLogin(),input.expectedContactEmail(),
          input.expectedPlaceholder(),input.expectedManagementEligible(),input.expectedEmployeeActive(),input.email(),input.active(),input.reason()));
    }
    @PutMapping("/api/admin/employees/{id}/account/link") public ResponseEntity<?> link(@PathVariable long id,@Valid @RequestBody Link input){return noStore(accounts.link(id,input.accountId(),input.candidateId(),input.reason()));}
    @PutMapping("/api/admin/employees/{id}/account/role") public ResponseEntity<?> role(@PathVariable long id,@Valid @RequestBody Role input){return noStore(accounts.role(id,input.accountId(),input.role(),input.reason()));}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    public ResponseEntity<?> invalid(){return ResponseEntity.status(HttpStatus.BAD_REQUEST).cacheControl(CacheControl.noStore()).body(Map.of("message","Revisa los datos de la cuenta."));}
    private static <T> ResponseEntity<T> noStore(T x){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(x);}
}
