package com.prakalpa.api.services;

import com.prakalpa.api.models.Roles;
import com.prakalpa.api.repository.RoleRepository;
import com.prakalpa.api.repository.UserRepository;
import com.prakalpa.api.interfacedto.UserInfo;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.config.CustomUserDetails;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class UserServices implements UserInfo {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RoleRepository roleRepository;


    @Override
    public void create(Users users) {
        userRepository.save(users);
    }

    public Users saveUser(Users users) {
        return userRepository.save(users);
    }

    @Override
    public Users getUsers(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return userRepository.findFirstByUsername(name)
                .or(() -> userRepository.findFirstByEmail(name))
                .orElse(null);
    }

    public boolean existsByUsername(String username) {
        return username != null && Boolean.TRUE.equals(userRepository.existsByUsername(username));
    }

    public boolean existsByEmail(String email) {
        return email != null && Boolean.TRUE.equals(userRepository.existsByEmail(email));
    }

    @Override
    public List<Users> getUserList() {
        return userRepository.findAll();
    }


    public Optional<Users> findOne(Long id){
        return userRepository.findById(id);
    }

    public UserDetails findOrCreateOAuthUser(String email, String name) {
        return findOrCreateOAuthUser("OAUTH", null, email, name, null);
    }

    public UserDetails findOrCreateOAuthUser(
            String provider,
            String providerId,
            String email,
            String name,
            String avatarUrl) {
        String normalizedProvider = (provider == null || provider.isBlank())
                ? "OAUTH"
                : provider.trim().toUpperCase();

        Optional<Users> existing = Optional.empty();
        if (providerId != null && !providerId.isBlank()) {
            existing = userRepository.findByAuthProviderAndProviderId(normalizedProvider, providerId.trim());
        }
        if (existing.isEmpty() && email != null && !email.isBlank()) {
            existing = userRepository.findByEmail(email)
                    .or(() -> userRepository.findByUsername(email));
        }

        Users userEntity = existing
                .map(user -> updateOAuthFieldsIfMissing(user, normalizedProvider, providerId, email, name, avatarUrl))
                .orElseGet(() -> {
                    Roles userRole = roleRepository.findByRoleName("ROLE_USERS")
                            .or(() -> roleRepository.findById(2L))
                            .orElseThrow(() -> new IllegalStateException("Role not found: ROLE_USERS"));
                    Users newUser = new Users();
                    newUser.setEmail(email);
                    newUser.setUsername(email);
                    newUser.setFirstName(truncate(name, 50));
                    newUser.setAuthProvider(normalizedProvider);
                    newUser.setProviderId(providerId != null && !providerId.isBlank() ? providerId.trim() : null);
                    newUser.setAvatarUrl(truncate(avatarUrl, 500));
                    newUser.setPassword(passwordEncoder.encode(java.util.UUID.randomUUID().toString()));
                    newUser.setRoles(userRole);
                    newUser.setEnabled(true);
                    newUser.setAccountNonLocked(true);
                    return userRepository.save(newUser);
                });

        return new CustomUserDetails(userEntity);
    }

    private Users updateOAuthFieldsIfMissing(
            Users user,
            String provider,
            String providerId,
            String email,
            String name,
            String avatarUrl) {
        boolean changed = false;
        if (user.getAuthProvider() == null || user.getAuthProvider().isBlank()) {
            user.setAuthProvider(provider);
            changed = true;
        }
        if ((user.getProviderId() == null || user.getProviderId().isBlank())
                && providerId != null && !providerId.isBlank()) {
            user.setProviderId(providerId.trim());
            changed = true;
        }
        if ((user.getEmail() == null || user.getEmail().isBlank())
                && email != null && !email.isBlank()) {
            user.setEmail(email);
            changed = true;
        }
        if ((user.getFirstName() == null || user.getFirstName().isBlank())
                && name != null && !name.isBlank()) {
            user.setFirstName(truncate(name, 50));
            changed = true;
        }
        if (avatarUrl != null && !avatarUrl.isBlank() && !avatarUrl.equals(user.getAvatarUrl())) {
            user.setAvatarUrl(truncate(avatarUrl, 500));
            changed = true;
        }
        return changed ? userRepository.save(user) : user;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

}
