package com.barstock.tenant;

import com.barstock.demo.WorkspaceDataSource;
import com.barstock.model.AppUser;
import com.barstock.model.TipEmployee;
import com.barstock.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Synthetic unit tests supplement real restricted-PostgreSQL HTTP and transaction tests. */
class EmployeeEmailAccountTests {
    private final Companies companies=mock(Companies.class);
    private final CompanyAccounts lifecycle=mock(CompanyAccounts.class);
    private final WorkspaceDataSource workspace=mock(WorkspaceDataSource.class);
    private final UserRepository users=mock(UserRepository.class);
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(4);
    private final TenantContext.Scope scope=new TenantContext.Scope(71L,"fixture-admin@example.invalid","",false,"",0);
    private EmployeeAccounts accounts;
    @BeforeEach void fixture(){
        when(companies.enabled()).thenReturn(true);when(lifecycle.lockCompanyAndActor()).thenReturn(scope);
        when(users.saveAndFlush(any(AppUser.class))).thenAnswer(call->{AppUser u=call.getArgument(0);ReflectionTestUtils.setField(u,"id",101L);return u;});
        accounts=new EmployeeAccounts(companies,lifecycle,workspace,mock(TipEmployeeRepository.class),users,mock(BarLocationRepository.class),mock(JdbcTemplate.class),passwords);
    }
    @Test void createsIndividualBcryptCredentialFromNormalizedEmailAndSector()throws Exception{
        try(var ignored=TenantContext.enter(scope)){
            var manager=accounts.provisionEmail("Synthetic Manager","  FIXTURE-MANAGER@Example.Invalid  ",TipEmployee.Sector.MANAGERS,true);
            var waiter=accounts.provisionEmail("Synthetic Waiter","fixture-waiter@example.invalid",TipEmployee.Sector.FLOOR,true);
            var inactive=accounts.provisionEmail("Synthetic Cook","fixture-cook@example.invalid",TipEmployee.Sector.KITCHEN,false);
            var captor=ArgumentCaptor.forClass(AppUser.class);verify(users,times(3)).saveAndFlush(captor.capture());
            var rows=captor.getAllValues();assertEquals("fixture-manager@example.invalid",manager.login());assertEquals("COMPANY_ADMIN",manager.role());
            assertEquals("EMPLOYEE",waiter.role());assertEquals("EMPLOYEE",inactive.role());assertFalse(inactive.active());
            assertNotEquals(manager.temporaryPassword(),waiter.temporaryPassword());assertNotEquals(waiter.temporaryPassword(),inactive.temporaryPassword());
            for(var i=0;i<rows.size();i++){
                var u=rows.get(i);var secret=java.util.List.of(manager,waiter,inactive).get(i);assertEquals(71L,u.getCompanyId());assertTrue(u.getMustChangePassword());
                assertEquals(32,secret.temporaryPassword().length());assertTrue(passwords.matches(secret.temporaryPassword(),u.getPasswordHash()));
                assertNotEquals(secret.temporaryPassword(),u.getPasswordHash());assertFalse(secret.toString().contains(secret.temporaryPassword()));
            }
            var reason=ArgumentCaptor.forClass(String.class);verify(companies,times(3)).record(eq(scope.actor()),eq(scope.companyId()),eq("PROVISION_EMPLOYEE_EMAIL"),reason.capture());
            for(var audit:reason.getAllValues())assertFalse(audit.contains(manager.temporaryPassword())||audit.contains(waiter.temporaryPassword())||audit.contains(inactive.temporaryPassword()));
        }
    }
    @Test void existingOrConcurrentDuplicateDoesNotResetExistingAccountOrAudit()throws Exception{
        try(var ignored=TenantContext.enter(scope)){
            when(users.existsByEmailIgnoreCase("used@example.invalid")).thenReturn(true);
            assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Synthetic Employee","USED@example.invalid",TipEmployee.Sector.FLOOR,true)).getStatusCode());
            verify(users,never()).saveAndFlush(any());
            when(users.saveAndFlush(any(AppUser.class))).thenThrow(new DataIntegrityViolationException("synthetic duplicate"));
            assertEquals(HttpStatus.CONFLICT,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Synthetic Employee","race@example.invalid",TipEmployee.Sector.FLOOR,true)).getStatusCode());
            verify(companies,never()).record(anyString(),anyLong(),anyString(),anyString());
        }
    }
    @Test void masterDemoOrdinaryAndUnscopedRequestsCannotIssueCredentials()throws Exception{
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Fixture","admin@example.invalid",TipEmployee.Sector.MANAGERS,true)).getStatusCode());
        try(var ignored=TenantContext.enter(new TenantContext.Scope(71L,"fixture-master@example.invalid","Support fixture",true,"",0))){
            assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Fixture","admin@example.invalid",TipEmployee.Sector.MANAGERS,true)).getStatusCode());
        }
        try(var ignored=TenantContext.enter(scope)){
            when(workspace.isDemo()).thenReturn(true);
            assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Fixture","admin@example.invalid",TipEmployee.Sector.MANAGERS,true)).getStatusCode());
            when(workspace.isDemo()).thenReturn(false);when(lifecycle.lockCompanyAndActor()).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));
            assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->accounts.provisionEmail("Fixture","admin@example.invalid",TipEmployee.Sector.MANAGERS,true)).getStatusCode());
        }
        verify(users,never()).saveAndFlush(any());verify(companies,never()).record(anyString(),anyLong(),anyString(),anyString());
    }
}
