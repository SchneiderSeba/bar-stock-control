package com.barstock.model;

import jakarta.persistence.*;

@Entity
public class TipEmployee {
    public enum Team { FLOOR, KITCHEN, MANAGER }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 140) private String name;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Team team;
    @Column(nullable = false) private boolean active = true;
    @Column(length=120) private String position;
    // Historical labels outside the catalog are retained separately; new edits cannot manufacture them.
    @Column(name="legacy_position",length=120) private String legacyPosition;
    @Enumerated(EnumType.STRING) private Sector sector;
    @Column(length=180) private String email;
    @Column(length=60) private String phone;
    @Column(precision=10,scale=2) private java.math.BigDecimal hourlyCost;
    // Authentication is a separate identity; availability and operational profile remain distinct.
    @Column(name="user_id",unique=true) private Long userId;
    @Column(name="home_location_id") private Long homeLocationId;
    public Long getUserId(){return userId;} public void setUserId(Long value){userId=value;}
    public Long getHomeLocationId(){return homeLocationId;} public void setHomeLocationId(Long value){homeLocationId=value;}
    public enum Sector { MANAGERS, BAR, FLOOR, KITCHEN }
    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String value) { name = value; }
    public Team getTeam() { return team; }
    public void setTeam(Team value) { team = value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active = value; }
    public String getPosition(){return position==null?legacyPosition:position;}
    public boolean isLegacyPosition(){return position==null&&legacyPosition!=null;}
    public void setPosition(EmployeePosition value){position=value.label();legacyPosition=null;}
    public Sector getSector(){return sector;} public void setSector(Sector value){sector=value;}
    public String getEmail(){return email;} public void setEmail(String value){email=value;}
    public String getPhone(){return phone;} public void setPhone(String value){phone=value;}
    public java.math.BigDecimal getHourlyCost(){return hourlyCost;} public void setHourlyCost(java.math.BigDecimal value){hourlyCost=value;}
}
