package com.prakalpa.api.services;

import com.prakalpa.api.repository.RoleRepository;
import com.prakalpa.api.interfacedto.RoleInfo;
import com.prakalpa.api.models.Roles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class RoleServices implements RoleInfo {
    @Autowired
    private RoleRepository roleRepository;

    @Override
    public void Create(Roles roles) {
        roleRepository.save(roles);
    }

    @Override
    public Roles findById(Long Id) {
        return roleRepository.findById(Id).orElse(null);
    }

    public Roles findByRoleName(String roleName) {
        if (roleName == null || roleName.isBlank()) {
            return null;
        }
        String trimmed = roleName.trim();
        Roles direct = roleRepository.findByRoleName(trimmed).orElse(null);
        if (direct != null) {
            return direct;
        }
        String normalized = trimmed.toUpperCase();
        if (!normalized.startsWith("ROLE_")) {
            normalized = "ROLE_" + normalized;
        }
        return roleRepository.findByRoleName(normalized).orElse(null);
    }

    @Override
    public List<Roles> roles() {
        return roleRepository.findAll();
    }
}
