package com.prakalpa.api.controllers;

import com.prakalpa.api.config.CustomUserDetails;
import com.prakalpa.api.config.JwtTokenProvider;
import com.prakalpa.api.dto.LoginRequest;
import com.prakalpa.api.models.Roles;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.RoleServices;
import com.prakalpa.api.services.UserServices;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider tokenProvider;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private UserServices userServices;

    @Mock
    private RoleServices roleServices;

    private UserController userController;

    @BeforeEach
    void setUp() {
        userController = new UserController(authenticationManager, tokenProvider);
        ReflectionTestUtils.setField(userController, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(userController, "userServices", userServices);
        ReflectionTestUtils.setField(userController, "roleServices", roleServices);
    }

    @Test
    void createUsersReturnsCreatedUserEntityAndResolvesCapitalIdRoleJson() throws Exception {
        String json = "{\"username\":\"jdoe\",\"email\":\"jdoe@example.com\",\"role\":{\"Id\":1}}";
        Users payload = new ObjectMapper().readValue(json, Users.class);
        assertNotNull(payload.getRoles());
        assertEquals(1L, payload.getRoles().getId());

        Roles adminRole = new Roles(1L);
        adminRole.setRoleName("ROLE_ADMIN");

        when(roleServices.findById(1L)).thenReturn(adminRole);
        when(userServices.existsByUsername("jdoe")).thenReturn(false);
        when(userServices.existsByEmail("jdoe@example.com")).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("hashed");
        when(userServices.saveUser(any(Users.class))).thenAnswer(inv -> {
            Users saved = inv.getArgument(0);
            saved.setId(42L);
            return saved;
        });

        ResponseEntity<?> response = userController.createUsers(payload);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertInstanceOf(Users.class, response.getBody());
        Users created = (Users) response.getBody();
        assertEquals(42L, created.getId());
        assertEquals("ROLE_ADMIN", created.getRoles().getRoleName());
    }

    @Test
    void createUsersRejectsDuplicateEmailWithMessageMap() {
        Roles userRole = new Roles(2L);
        userRole.setRoleName("ROLE_USERS");

        Users payload = new Users();
        payload.setUsername("newuser");
        payload.setEmail("dup@example.com");

        when(roleServices.findById(2L)).thenReturn(userRole);
        when(userServices.existsByUsername("newuser")).thenReturn(false);
        when(userServices.existsByEmail("dup@example.com")).thenReturn(true);

        ResponseEntity<?> response = userController.createUsers(payload);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(Map.of("message", "Error: Email is already taken"), response.getBody());
    }

    @Test
    void unauthenticatedProfileAndMeReturnUnauthorizedInsteadOfNpe() {
        ResponseEntity<?> profile = userController.getCurrentUserProfile(null);
        ResponseEntity<?> me = userController.getLoggedInUser(null);

        assertEquals(HttpStatus.UNAUTHORIZED, profile.getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, me.getStatusCode());
    }

    @Test
    void loggedInUserReturnsFreshEntityFromPrincipalId() {
        Users user = new Users();
        user.setId(7L);
        user.setUsername("alok@gmail.com");
        Roles role = new Roles(2L);
        role.setRoleName("ROLE_USERS");
        user.setRoles(role);

        CustomUserDetails details = new CustomUserDetails(user);
        Authentication auth = new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());

        when(userServices.findOne(7L)).thenReturn(Optional.of(user));

        ResponseEntity<?> response = userController.getLoggedInUser(auth);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(user, response.getBody());
    }

    @Test
    void manualLoginAndRegisterAreDisabledInFavorOfOAuth() {
        LoginRequest req = new LoginRequest();
        req.setUsername("alok@gmail.com");
        req.setPassword("secret");

        ResponseEntity<?> loginResp = userController.authenticateUser(req);
        ResponseEntity<?> registerResp = userController.registerUser(new Users());

        assertEquals(HttpStatus.FORBIDDEN, loginResp.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, registerResp.getStatusCode());
    }

    @Test
    void updateUserRoleReplacesOldRoleWithNewRole() {
        Roles oldRole = new Roles(2L);
        oldRole.setRoleName("ROLE_USERS");

        Roles newRole = new Roles(1L);
        newRole.setRoleName("ROLE_ADMIN");

        Users target = new Users();
        target.setId(9L);
        target.setUsername("wdpcare@gmail.com");
        target.setRoles(oldRole);

        when(userServices.findOne(9L)).thenReturn(Optional.of(target));
        when(roleServices.findById(1L)).thenReturn(newRole);
        when(userServices.saveUser(any(Users.class))).thenAnswer(inv -> inv.getArgument(0));

        ResponseEntity<?> response = userController.updateUserRole(9L, Map.of("roleId", 1, "roleName", "ROLE_ADMIN"));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(Users.class, response.getBody());
        Users updated = (Users) response.getBody();
        assertEquals(newRole, updated.getRoles());
        assertEquals("ROLE_ADMIN", updated.getRoles().getRoleName());
    }

    @Test
    void createUsersResolvesRoleNameEvenWhenDefaultIdPresent() {
        Roles teamLeadRole = new Roles(5L);
        teamLeadRole.setRoleName("ROLE_TEAMLEAD");

        Users requestUser = new Users();
        requestUser.setUsername("lead@example.com");
        requestUser.setEmail("lead@example.com");
        requestUser.getRoles().setRoleName("ROLE_TEAMLEAD");

        when(roleServices.findByRoleName("ROLE_TEAMLEAD")).thenReturn(teamLeadRole);
        when(userServices.existsByUsername("lead@example.com")).thenReturn(false);
        when(userServices.existsByEmail("lead@example.com")).thenReturn(false);
        when(passwordEncoder.encode(any())).thenReturn("encoded");
        when(userServices.saveUser(any(Users.class))).thenAnswer(inv -> inv.getArgument(0));

        ResponseEntity<?> response = userController.createUsers(requestUser);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertInstanceOf(Users.class, response.getBody());
        Users created = (Users) response.getBody();
        assertEquals(teamLeadRole, created.getRoles());
    }
}
