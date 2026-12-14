package com.prakalpa.api.controllers;

import com.prakalpa.api.config.CustomUserDetails;
import com.prakalpa.api.config.JwtTokenProvider;
import com.prakalpa.api.dto.AuthResponse;
import com.prakalpa.api.dto.LoginRequest;
import com.prakalpa.api.models.Roles;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.RoleServices;
import com.prakalpa.api.services.UserServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;


import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.stream.Collectors;


@RestController
@RequestMapping("/api/v1")
public class UserController {
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;

    // Constructor Injection
    public UserController(AuthenticationManager authenticationManager, JwtTokenProvider tokenProvider) {
        this.authenticationManager = authenticationManager;
        this.tokenProvider = tokenProvider;
    }

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserServices userServices;

    @Autowired
    private RoleServices roleServices;

    @GetMapping("/users/profile")
    public Users getCurrentUserProfile(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return userDetails.getUserDetails();
    }

    @PostMapping("/auth/register")
    public ResponseEntity<?> registerUser(@RequestBody Users user) {
        Roles roles = resolveRole(user);
        if (roles == null) {
            return ResponseEntity.badRequest().body("Error: Role not found");
        }
        String username = firstNonBlank(user.getUsername(), user.getEmail());
        if (username == null) {
            return ResponseEntity.badRequest().body("Error: Username or email is required");
        }
        if (userServices.getUsers(username) != null) {
            return ResponseEntity.badRequest().body("Error: Username is already taken");
        }
        if (user.getPassword() == null || user.getPassword().isBlank()) {
            return ResponseEntity.badRequest().body("Error: Password is required");
        }
        user.setUsername(username);
        user.setEmail(firstNonBlank(user.getEmail(), username));
        user.setRoles(roles);
        if (user.getAuthProvider() == null || user.getAuthProvider().isBlank()) {
            user.setAuthProvider("LOCAL");
        }
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        userServices.create(user);
        return ResponseEntity.ok("Registered successfully!");
    }


    @PostMapping("/auth/login")
    public ResponseEntity<?> authenticateUser(@RequestBody LoginRequest loginRequest) {
        try {
            // 1. Authenticate username and password
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            loginRequest.getUsername(),
                            loginRequest.getPassword()
                    )
            );

            // 2. Set authentication in Security Context
            SecurityContextHolder.getContext().setAuthentication(authentication);

            // 3. Extract roles/authorities
            List<String> roles = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList());

            // 4. Generate JWT Token
            String jwt = tokenProvider.generateToken(authentication, roles);

            Long userId = null;
            String role = roles.isEmpty() ? null : roles.get(0);
            if (authentication.getPrincipal() instanceof CustomUserDetails customUserDetails) {
                Users entity = customUserDetails.getUserDetails();
                userId = entity.getId();
                if (entity.getRoles() != null) {
                    role = entity.getRoles().getRoleName();
                }
            }

            // 5. Return token response
            return ResponseEntity.ok(new AuthResponse(jwt, userId, role));

        } catch (AuthenticationException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid username or password");
        }
    }

    @GetMapping(path = {"/admin/users", "/users"})
    public List<Users> findAll(){
        return userServices.getUserList();
    }

    @GetMapping("/users/me") // Recommended endpoint for current logged-in user
    public ResponseEntity<Users> getLoggedInUser(Authentication authentication) {
        String currentUsername = authentication.getName();
        Users user = userServices.getUsers(currentUsername);
        return ResponseEntity.ok(user);
    }

    @PostMapping(path = "/users/create")
    public ResponseEntity<?> createUsers(@RequestBody Users users) {
        Roles roles = resolveRole(users);
        if (roles == null) {
            return ResponseEntity.badRequest().body("Error: Role not found");
        }
        String username = firstNonBlank(users.getUsername(), users.getEmail());
        if (username == null) {
            return ResponseEntity.badRequest().body("Error: Username or email is required");
        }
        if (userServices.getUsers(username) != null) {
            return ResponseEntity.badRequest().body("Error: Username is already taken");
        }
        String rawPassword = firstNonBlank(users.getPassword(), username);
        users.setUsername(username);
        users.setEmail(firstNonBlank(users.getEmail(), username));
        users.setRoles(roles);
        if (users.getAuthProvider() == null || users.getAuthProvider().isBlank()) {
            users.setAuthProvider("LOCAL");
        }
        users.setPassword(passwordEncoder.encode(rawPassword));
        userServices.create(users);
        return ResponseEntity.ok("Registered successfully!");
    }

    private Roles resolveRole(Users user) {
        if (user.getRoles() != null && user.getRoles().getId() != null) {
            Roles found = roleServices.findById(user.getRoles().getId());
            if (found != null) {
                return found;
            }
        }
        return roleServices.findById(2L);
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }
}