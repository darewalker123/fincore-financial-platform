package com.fincore.user;

import com.fincore.common.ApiException;import com.fincore.security.JwtService;
import com.fincore.audit.AuditService;
import jakarta.validation.Valid;import jakarta.validation.constraints.*;
import org.springframework.http.*;import org.springframework.security.core.Authentication;import org.springframework.security.crypto.password.PasswordEncoder;import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;

@RestController @RequestMapping("/api/v1/auth") @Tag(name="Authentication")
public class AuthController {
 public record RegisterRequest(@Email @NotBlank String email,@NotBlank @Size(min=10,max=72) String password,@NotBlank @Size(max=120) String fullName){}
 public record LoginRequest(@Email @NotBlank String email,@NotBlank String password){}
 private final UserRepository users;private final PasswordEncoder encoder;private final JwtService jwt;private final AuditService audit;
 public AuthController(UserRepository users,PasswordEncoder encoder,JwtService jwt,AuditService audit){this.users=users;this.encoder=encoder;this.jwt=jwt;this.audit=audit;}
 @Operation(summary="Register customer",description="Public registration always creates a CUSTOMER; request role values are not accepted.")
 @PostMapping("/register") ResponseEntity<?> register(@Valid @RequestBody RegisterRequest r){if(users.findByEmailIgnoreCase(r.email()).isPresent())throw new ApiException(HttpStatus.CONFLICT,"Email already registered");User u=users.save(new User(r.email().toLowerCase(),encoder.encode(r.password()),r.fullName(),"CUSTOMER"));audit.record(u.getId(),"USER_REGISTERED","USER",u.getId().toString(),"{}");return ResponseEntity.status(201).body(Map.of("id",u.getId(),"email",u.getEmail(),"role",u.getRole()));}
 @Operation(summary="Sign in",description="Public email/password login; returns a signed JWT access token.")
 @PostMapping("/login") Map<String,String> login(@Valid @RequestBody LoginRequest r){User u=users.findByEmailIgnoreCase(r.email()).orElseThrow(()->new ApiException(HttpStatus.UNAUTHORIZED,"Invalid credentials"));if(!encoder.matches(r.password(),u.getPasswordHash()))throw new ApiException(HttpStatus.UNAUTHORIZED,"Invalid credentials");audit.record(u.getId(),"LOGIN_SUCCEEDED","USER",u.getId().toString(),"{}");return Map.of("accessToken",jwt.issue(u),"tokenType","Bearer");}
 @Operation(summary="Get current profile",security=@SecurityRequirement(name="bearerAuth"))
 @GetMapping("/me") Map<String,String> me(Authentication a){User u=users.findByEmailIgnoreCase(a.getName()).orElseThrow(()->ApiException.notFound("User not found"));return Map.of("id",u.getId().toString(),"email",u.getEmail(),"fullName",u.getFullName(),"role",u.getRole());}
}
