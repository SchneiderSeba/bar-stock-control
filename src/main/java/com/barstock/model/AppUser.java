package com.barstock.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;

@Entity
@Table(name = "app_users")
public class AppUser {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true, length = 180) private String email;
    @Column(nullable = false, length = 120) private String name;
    @JsonIgnore @Column(nullable = false, length = 100) private String passwordHash;
    @Column(nullable = false, length = 20) private String role = "USER";
    @Column(name="company_id") private Long companyId;
    @Column(name="must_change_password") private Boolean mustChangePassword=false;
    @ColumnDefault("true") @Column(nullable=false) private boolean active=true;
    @JsonIgnore @ColumnDefault("0") @Column(name="session_version",nullable=false) private long sessionVersion=0;
    public boolean isActive(){return active;}
    public void setActive(boolean active){this.active=active;}
    public long getSessionVersion(){return sessionVersion;}
    public void setSessionVersion(long version){this.sessionVersion=version;}
    public Long getCompanyId(){return companyId;}
    public void setCompanyId(Long id){companyId=id;}
    public boolean getMustChangePassword(){return Boolean.TRUE.equals(mustChangePassword);}
    public void setMustChangePassword(boolean value){mustChangePassword=value;}
    public Long getId() { return id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String hash) { this.passwordHash = hash; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}
