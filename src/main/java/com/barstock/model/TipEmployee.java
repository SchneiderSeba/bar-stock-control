package com.barstock.model;

import jakarta.persistence.*;

@Entity
public class TipEmployee {
    public enum Team { FLOOR, KITCHEN, MANAGER }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 140) private String name;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Team team;
    @Column(nullable = false) private boolean active = true;
    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String value) { name = value; }
    public Team getTeam() { return team; }
    public void setTeam(Team value) { team = value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active = value; }
}
