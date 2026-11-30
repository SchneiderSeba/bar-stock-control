package com.barstock.repository;
import com.barstock.model.TipEmployee;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface TipEmployeeRepository extends JpaRepository<TipEmployee, Long> {
    List<TipEmployee> findAllByOrderByNameAsc();
}
