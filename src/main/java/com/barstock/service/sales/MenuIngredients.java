package com.barstock.service.sales;

import com.barstock.model.MenuRecipe;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public final class MenuIngredients {
    public record Ingredient(Long productId, BigDecimal amountMl) {}
    private final ObjectMapper json;

    MenuIngredients(ObjectMapper json) {
        this.json = json;
    }

    public List<Ingredient> read(MenuRecipe recipe) {
        try {
            List<Ingredient> result = json.readValue(recipe.ingredientsJson, new TypeReference<>() {});
            if (result == null || result.isEmpty()) throw new IllegalStateException("Receta guardada sin ingredientes");
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Receta guardada inválida", e);
        }
    }

    public String write(List<Ingredient> ingredients) throws com.fasterxml.jackson.core.JsonProcessingException {
        return json.writeValueAsString(ingredients);
    }
}
