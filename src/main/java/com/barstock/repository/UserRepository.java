package com.barstock.repository;
import com.barstock.model.AppUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;
public interface UserRepository extends JpaRepository<AppUser, Long> {
    java.util.List<AppUser> findAllByCompanyId(Long companyId);
    Optional<AppUser> findByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCaseAndIdNot(String email,Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.id=:id")
    Optional<AppUser> lockById(@Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.email=:email")
    Optional<AppUser> lockByEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.id=:id and u.companyId=:company")
    Optional<AppUser> lockByIdAndCompany(@Param("id") long id,@Param("company") long company);

    long countByCompanyIdAndRoleAndActiveTrue(Long companyId,String role);

    /** Compare-and-set: a concurrent disable/reset/password change must never be overwritten. */
    @Transactional @Modifying(clearAutomatically=true, flushAutomatically=true)
    @Query("update AppUser u set u.passwordHash=:hash,u.mustChangePassword=false,u.sessionVersion=u.sessionVersion+1 where u.id=:id and u.active=true and u.sessionVersion=:version")
    int updateOwnPassword(@Param("id") long id,@Param("version") long version,@Param("hash") String hash);
}
