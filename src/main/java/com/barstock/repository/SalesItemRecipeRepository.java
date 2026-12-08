package com.barstock.repository;

import com.barstock.model.SalesItemRecipe;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SalesItemRecipeRepository extends JpaRepository<SalesItemRecipe,Long> {
    Optional<SalesItemRecipe> findByItemName(String itemName);
}
