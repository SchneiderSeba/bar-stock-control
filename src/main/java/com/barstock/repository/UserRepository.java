package com.barstock.repository;
import com.barstock.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface UserRepository extends JpaRepository<AppUser, Long> {
    java.util.List<AppUser> findAllByCompanyId(Long companyId);
    Optional<AppUser> findByEmail(String email);
}
