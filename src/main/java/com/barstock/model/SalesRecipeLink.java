package com.barstock.model;

import jakarta.persistence.*;

@Entity @Table(name="sales_recipe_links")
public class SalesRecipeLink {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,unique=true,length=255) public String sku;
    @Column(nullable=false) public Long recipeId;
}
