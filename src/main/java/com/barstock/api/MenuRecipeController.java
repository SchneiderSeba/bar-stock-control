package com.barstock.api;

import com.barstock.model.MenuRecipe;
import com.barstock.model.Product;
import com.barstock.repository.MenuRecipeRepository;
import com.barstock.repository.ProductRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@RestController @RequestMapping("/api/recipes")
public class MenuRecipeController {
    private final MenuRecipeRepository recipes;
    private final ProductRepository products;
    private final ObjectMapper json;
    public MenuRecipeController(MenuRecipeRepository recipes,ProductRepository products,ObjectMapper json){this.recipes=recipes;this.products=products;this.json=json;}
    public record Ingredient(Long productId,BigDecimal amountMl) {}
    public record Input(String name,List<Ingredient> ingredients) {}
    public record View(Long id,String name,List<Ingredient> ingredients) {}
    public static List<Ingredient> ingredients(MenuRecipe recipe,ObjectMapper json){
        try{return json.readValue(recipe.ingredientsJson,new TypeReference<List<Ingredient>>(){});}
        catch(Exception e){throw new IllegalStateException("Receta guardada inválida",e);}
    }
    private View view(MenuRecipe recipe){return new View(recipe.id,recipe.name,ingredients(recipe,json));}
    @GetMapping public List<View> list(){return recipes.findAllByOrderByNameAsc().stream().map(this::view).toList();}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) @Transactional public View create(@RequestBody Input input) throws Exception {
        MenuRecipe recipe=new MenuRecipe();save(recipe,input);return view(recipes.save(recipe));
    }
    @PutMapping("/{id}") @Transactional public View update(@PathVariable Long id,@RequestBody Input input) throws Exception {
        MenuRecipe recipe=recipes.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Receta inexistente"));
        save(recipe,input);return view(recipes.save(recipe));
    }
    private void save(MenuRecipe recipe,Input input) throws Exception {
        if(input==null||input.name()==null||input.name().isBlank()||input.name().trim().length()>255)throw bad("Indica un nombre de receta válido");
        String name=input.name().trim();
        if(recipes.existsByNameIgnoreCaseAndIdNot(name,recipe.id==null?-1L:recipe.id))throw bad("Ya existe una receta con ese nombre");
        if(input.ingredients()==null||input.ingredients().isEmpty())throw bad("Agrega al menos un producto a la receta");
        Set<Long> used=new HashSet<>();
        for(Ingredient ingredient:input.ingredients()){
            if(ingredient==null||ingredient.productId()==null||!used.add(ingredient.productId())||ingredient.amountMl()==null
                ||ingredient.amountMl().signum()<=0||ingredient.amountMl().scale()>3||ingredient.amountMl().precision()-ingredient.amountMl().scale()>12)throw bad("Producto o cantidad inválida en la receta");
            Product product=products.findById(ingredient.productId()).orElseThrow(()->bad("Producto inexistente en la receta"));
            if(!product.isActive())throw bad("Producto inactivo: "+product.getName());
            if(!"keg".equals(product.getUnit())&&!"L".equalsIgnoreCase(product.getUnit())&&!"ml".equalsIgnoreCase(product.getUnit())
                &&(product.getVolumeMl()==null||product.getVolumeMl()<=0))throw bad("Configura los ml por unidad de "+product.getName()+" en Productos");
        }
        recipe.name=name;recipe.ingredientsJson=json.writeValueAsString(input.ingredients());
    }
    private ResponseStatusException bad(String reason){return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);}
}
