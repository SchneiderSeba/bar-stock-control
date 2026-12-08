package com.barstock.model;

import jakarta.persistence.*;

@Entity @Table(name="menu_recipes")
public class MenuRecipe {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,unique=true,length=255) public String name;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.LONGVARCHAR)
    @Column(nullable=false) public String ingredientsJson;
}
