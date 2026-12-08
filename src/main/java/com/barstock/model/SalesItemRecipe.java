package com.barstock.model;

import jakarta.persistence.*;

@Entity @Table(name="sales_item_recipes")
public class SalesItemRecipe {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,unique=true,length=255) public String itemName;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.LONGVARCHAR)
    @Column(nullable=false) public String recipeJson;
}
