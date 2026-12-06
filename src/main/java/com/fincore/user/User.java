package com.fincore.user;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="app_users")
public class User {
 @Id private UUID id; @Column(nullable=false,unique=true,length=254) private String email;
 @Column(name="password_hash",nullable=false,length=100) private String passwordHash;
 @Column(name="full_name",nullable=false,length=120) private String fullName;
 @Column(nullable=false,length=20) private String role;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 protected User() {}
 public User(String email,String passwordHash,String fullName,String role){this.id=UUID.randomUUID();this.email=email;this.passwordHash=passwordHash;this.fullName=fullName;this.role=role;this.createdAt=Instant.now();}
 public UUID getId(){return id;} public String getEmail(){return email;} public String getPasswordHash(){return passwordHash;} public String getFullName(){return fullName;} public String getRole(){return role;}
}
