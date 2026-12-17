package com.prakalpa.api.controllers;

import com.prakalpa.api.config.CustomUserDetails;
import com.prakalpa.api.config.JwtTokenProvider;
import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.dto.AuthResponse;
import com.prakalpa.api.dto.LoginRequest;
import com.prakalpa.api.models.Roles;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.RoleServices;
import com.prakalpa.api.services.UserServices;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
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
    public ResponseEntity<?> getCurrentUserProfile(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getUserDetails() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Unauthorized"));
        }
        return ResponseEntity.ok(userDetails.getUserDetails());
    }

    @PostMapping("/auth/register")
    public ResponseEntity<?> registerUser(@RequestBody Users user) {
        return createUserAccount(user, true, false);
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> authenticateUser(@RequestBody LoginRequest loginRequest) {
        if (loginRequest == null
                || loginRequest.getUsername() == null || loginRequest.getUsername().isBlank()
                || loginRequest.getPassword() == null || loginRequest.getPassword().isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Username and password are required"));
        }
        try {
            // 1. Authenticate username and password
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            loginRequest.getUsername().trim(),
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
                    .body(Map.of("message", "Invalid username or password"));
        }
    }

    @GetMapping(path = {"/admin/users", "/users"})
    public List<Users> findAll() {
        return userServices.getUserList();
    }

    @GetMapping("/users/me")
    public ResponseEntity<?> getLoggedInUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Unauthorized"));
        }
        Users user = null;
        if (authentication.getPrincipal() instanceof CustomUserDetails customUserDetails
                && customUserDetails.getUserDetails() != null) {
            Long id = customUserDetails.getUserDetails().getId();
            user = id != null
                    ? userServices.findOne(id).orElse(customUserDetails.getUserDetails())
                    : customUserDetails.getUserDetails();
        } else {
            user = userServices.getUsers(authentication.getName());
        }
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }
        return ResponseEntity.ok(user);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @PostMapping(path = "/users/create")
    public ResponseEntity<?> createUsers(@RequestBody Users users) {
        return createUserAccount(users, false, true);
    }

    @PreAuthorize(RoleConstants.HAS_MANAGEMENT_ACCESS)
    @RequestMapping(
            path = {"/admin/users/{id}/role", "/users/{id}/role"},
            method = {RequestMethod.PUT, RequestMethod.PATCH}
    )
    public ResponseEntity<?> updateUserRole(
            @PathVariable("id") Long userId,
            @RequestBody Map<String, Object> body) {
        if (userId == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "User ID is required"));
        }
        Users existingUser = userServices.findOne(userId).orElse(null);
        if (existingUser == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }
        if (body == null || body.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Role selection is required"));
        }

        Roles resolved = resolveRequestedRoleFromMap(body);
        if (resolved == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Role not found"));
        }

        existingUser.setRoles(resolved);
        Users updated = userServices.saveUser(existingUser);
        return ResponseEntity.ok(updated);
    }

    private Roles resolveRequestedRoleFromMap(Map<String, Object> body) {
        Object nestedRole = body.get("role");
        if (nestedRole instanceof Map<?, ?> roleMap) {
            Roles fromNested = lookupRoleFromFields(roleMap.get("id") != null ? roleMap.get("id") : roleMap.get("Id"),
                    roleMap.get("roleName"));
            if (fromNested != null) {
                return fromNested;
            }
        }
        Object directId = body.get("roleId") != null ? body.get("roleId")
                : (body.get("id") != null ? body.get("id") : body.get("Id"));
        Object directName = body.get("roleName") != null ? body.get("roleName") : body.get("role");
        return lookupRoleFromFields(directId, directName);
    }

    private Roles lookupRoleFromFields(Object rawId, Object rawName) {
        if (rawId != null && !String.valueOf(rawId).isBlank()) {
            try {
                Long roleId = Long.parseLong(String.valueOf(rawId).trim());
                Roles found = roleServices.findById(roleId);
                if (found != null) {
                    return found;
                }
            } catch (NumberFormatException ignored) {
                // Fall back to roleName lookup
            }
        }
        if (rawName != null && !(rawName instanceof Map<?, ?>)) {
            String roleName = String.valueOf(rawName).trim();
            if (!roleName.isBlank()) {
                return roleServices.findByRoleName(roleName);
            }
        }
        return null;
    }

    private ResponseEntity<?> createUserAccount(Users user, boolean requirePassword, boolean returnEntity) {
        if (user == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "User payload is required"));
        }
        Roles roles = resolveRole(user);
        if (roles == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Role not found"));
        }
        String username = firstNonBlank(user.getUsername(), user.getEmail());
        if (username == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Username or email is required"));
        }
        String email = firstNonBlank(user.getEmail(), username);
        if (userServices.existsByUsername(username)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Username is already taken"));
        }
        if (email != null && userServices.existsByEmail(email)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Email is already taken"));
        }
        if (requirePassword && (user.getPassword() == null || user.getPassword().isBlank())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Error: Password is required"));
        }

        String rawPassword = firstNonBlank(user.getPassword(), username);
        user.setUsername(username);
        user.setEmail(email);
        user.setFirstName(truncate(user.getFirstName(), 50));
        user.setLastName(truncate(user.getLastName(), 50));
        user.setRoles(roles);
        if (user.getAuthProvider() == null || user.getAuthProvider().isBlank()) {
            user.setAuthProvider("LOCAL");
        }
        user.setPassword(passwordEncoder.encode(rawPassword));
        Users saved = userServices.saveUser(user);

        if (returnEntity) {
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        }
        return ResponseEntity.ok(Map.of(
                "message", "Registered successfully!",
                "userId", saved.getId()
        ));
    }

    private Roles resolveRole(Users user) {
        Roles requested = user.getRoles();
        if (requested != null) {
            if (requested.getId() != null) {
                Roles byId = roleServices.findById(requested.getId());
                if (byId != null) {
                    return byId;
                }
                if (requested.getId() != 2L) {
                    return null;
                }
            }
            if (requested.getRoleName() != null && !requested.getRoleName().isBlank()) {
                return roleServices.findByRoleName(requested.getRoleName());
            }
        }
        Roles defaultRole = roleServices.findByRoleName("ROLE_USERS");
        return defaultRole != null ? defaultRole : roleServices.findById(2L);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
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