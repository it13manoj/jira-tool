package com.prakalpa.api.config;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import java.util.Set;

public final class RoleConstants {

    private RoleConstants() {}

    public static final String HAS_INTEGRATION_ACCESS =
            "hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ROLE_WEBMANAGER','ROLE_SEOMANAGER','ROLE_SALESMANGER','ROLE_MANAGER')";

    public static final String HAS_MANAGER_ACCESS =
            "hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ROLE_WEBMANAGER','ROLE_SEOMANAGER','ROLE_SALESMANGER','ROLE_MANAGER')";

    public static final String HAS_LEAD_ACCESS =
            "hasAnyAuthority('ROLE_TEMALEADS','ROLE_WEBLEADS','ROLE_SEOLEADS','ROLE_SALESLEAD','ROLE_TEAMLEAD','ROLE_LEAD')";

    public static final String HAS_MANAGEMENT_ACCESS =
            "hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ROLE_WEBMANAGER','ROLE_SEOMANAGER','ROLE_SALESMANGER','ROLE_MANAGER',"
                    + "'ROLE_TEMALEADS','ROLE_WEBLEADS','ROLE_SEOLEADS','ROLE_SALESLEAD','ROLE_TEAMLEAD','ROLE_LEAD')";

    public static final Set<String> INTEGRATION_ROLES = Set.of(
            "ROLE_ADMIN", "ROLE_HR", "ROLE_WEBMANAGER", "ROLE_SEOMANAGER", "ROLE_SALESMANGER", "ROLE_MANAGER"
    );

    public static final Set<String> MANAGER_ROLES = Set.of(
            "ROLE_ADMIN", "ROLE_HR", "ROLE_WEBMANAGER", "ROLE_SEOMANAGER", "ROLE_SALESMANGER", "ROLE_MANAGER"
    );

    public static final Set<String> LEAD_ROLES = Set.of(
            "ROLE_TEMALEADS", "ROLE_WEBLEADS", "ROLE_SEOLEADS", "ROLE_SALESLEAD", "ROLE_TEAMLEAD", "ROLE_LEAD"
    );

    public static final Set<String> MANAGEMENT_ROLES = Set.of(
            "ROLE_ADMIN", "ROLE_HR",
            "ROLE_WEBMANAGER", "ROLE_SEOMANAGER", "ROLE_SALESMANGER", "ROLE_MANAGER",
            "ROLE_TEMALEADS", "ROLE_WEBLEADS", "ROLE_SEOLEADS", "ROLE_SALESLEAD", "ROLE_TEAMLEAD", "ROLE_LEAD"
    );

    public static final String[] ALL_USER_ROLES = {
            "ROLE_ADMIN", "ROLE_HR",
            "ROLE_WEBMANAGER", "ROLE_SEOMANAGER", "ROLE_SALESMANGER", "ROLE_MANAGER",
            "ROLE_TEMALEADS", "ROLE_WEBLEADS", "ROLE_SEOLEADS", "ROLE_SALESLEAD", "ROLE_TEAMLEAD", "ROLE_LEAD",
            "ROLE_USERS", "ROLE_USER", "ROLE_ENGINEER", "ROLE_DEVELOPER", "ROLE_SEO"
    };

    public static boolean hasAnyRole(Authentication authentication, Set<String> allowedRoles) {
        if (authentication == null || authentication.getAuthorities() == null) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if (allowedRoles.contains(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
