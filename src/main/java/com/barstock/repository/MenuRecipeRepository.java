package com.barstock.repository;

import com.barstock.model.MenuRecipe;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MenuRecipeRepository extends JpaRepository<MenuRecipe,Long> {
    List<MenuRecipe> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCaseAndIdNot(String name,Long id);
}
