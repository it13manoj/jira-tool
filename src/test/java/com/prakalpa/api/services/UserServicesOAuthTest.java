package com.prakalpa.api.services;

import com.prakalpa.api.models.Roles;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.repository.RoleRepository;
import com.prakalpa.api.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServicesOAuthTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserServices userServices;

    @Test
    void createsOAuthUserWithEmailAsLoginUsername() {
        String email = "person@example.com";
        Roles userRole = new Roles();
        userRole.setRoleName("ROLE_USERS");

        when(userRepository.findByEmail(email)).thenReturn(Optional.empty());
        when(roleRepository.findByRoleName("ROLE_USERS")).thenReturn(Optional.of(userRole));
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-random-password");
        when(userRepository.save(any(Users.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UserDetails user = userServices.findOrCreateOAuthUser(email, "Person Name");

        ArgumentCaptor<Users> savedUser = ArgumentCaptor.forClass(Users.class);
        verify(userRepository).save(savedUser.capture());
        assertEquals(email, savedUser.getValue().getEmail());
        assertEquals(email, savedUser.getValue().getUsername());
        assertEquals("Person Name", savedUser.getValue().getFirstName());
        assertEquals(userRole, savedUser.getValue().getRoles());
        assertEquals(email, user.getUsername());
        assertEquals("ROLE_USERS", user.getAuthorities().iterator().next().getAuthority());
    }
}
