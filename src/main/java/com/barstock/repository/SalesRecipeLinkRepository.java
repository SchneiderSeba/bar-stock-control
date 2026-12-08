package com.barstock.repository;

import com.barstock.model.SalesRecipeLink;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SalesRecipeLinkRepository extends JpaRepository<SalesRecipeLink,Long> {
    Optional<SalesRecipeLink> findBySku(String sku);
}
