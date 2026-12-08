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

    @Override
    public Users getUsers(String name) {
        Users users = null;
        Optional<Users> users1 = userRepository.findByUsername(name);
        if(users1.isPresent()){
            users = users1.get();
        }
        return users;
    }

    @Override
    public List<Users> getUserList() {
        return userRepository.findAll();
    }


    public Optional<Users> findOne(Long id){
        return userRepository.findById(id);
    }

    public UserDetails findOrCreateOAuthUser(String email, String name) {
        Users userEntity = userRepository.findByEmail(email)
                .or(() -> userRepository.findByUsername(email))
                .orElseGet(() -> {
                    Roles userRole = roleRepository.findByRoleName("ROLE_USERS")
                            .or(() -> roleRepository.findById(2L))
                            .orElseThrow(() -> new IllegalStateException("Role not found: ROLE_USERS"));
                    Users newUser = new Users();
                    newUser.setEmail(email);
                    newUser.setUsername(email);
                    if (name != null && !name.isBlank()) {
                        String trimmedName = name.trim();
                        newUser.setFirstName(trimmedName.length() > 50 ? trimmedName.substring(0, 50) : trimmedName);
                    }
                    newUser.setPassword(passwordEncoder.encode(java.util.UUID.randomUUID().toString()));
                    newUser.setRoles(userRole);
                    newUser.setEnabled(true);
                    newUser.setAccountNonLocked(true);
                    return userRepository.save(newUser);
                });

        return new CustomUserDetails(userEntity);
    }

}
