package com.prakalpa.api.controllers;

import com.prakalpa.api.config.CustomUserDetails;
import com.prakalpa.api.config.JwtTokenProvider;
import com.prakalpa.api.dto.AuthResponse;
import com.prakalpa.api.dto.OAuthLoginRequest;
import com.prakalpa.api.models.Users;
import com.prakalpa.api.services.GitTokenStorageService;
import com.prakalpa.api.services.OAuthTokenVerificationService;
import com.prakalpa.api.services.UserServices;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/auth/oauth")
public class OAuthAuthorizeController {

    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("google", "github", "bitbucket", "gitlab");
    private static final Set<String> GIT_PROVIDERS = Set.of("GITHUB", "BITBUCKET", "GITLAB");

    private final OAuthTokenVerificationService tokenVerificationService;
    private final UserServices userServices;
    private final JwtTokenProvider tokenProvider;
    private final GitTokenStorageService gitTokenStorageService;

    public OAuthAuthorizeController(
            OAuthTokenVerificationService tokenVerificationService,
            UserServices userServices,
            JwtTokenProvider tokenProvider,
            GitTokenStorageService gitTokenStorageService) {
        this.tokenVerificationService = tokenVerificationService;
        this.userServices = userServices;
        this.tokenProvider = tokenProvider;
        this.gitTokenStorageService = gitTokenStorageService;
    }

    @GetMapping("/authorize")
    public void authorize(@RequestParam String provider,
                          @RequestParam(required = false) String redirectUri,
                          HttpServletResponse response) throws IOException {
        String normalized = provider.toLowerCase().trim();
        if (!SUPPORTED_PROVIDERS.contains(normalized)) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Unsupported OAuth provider: " + provider);
            return;
        }

        UriComponentsBuilder builder = UriComponentsBuilder
                .fromPath("/api/v1/auth/oauth/authorization/" + normalized);

        if (redirectUri != null && !redirectUri.isBlank()) {
            builder.queryParam("redirectUri", redirectUri);
        }

        response.sendRedirect(builder.build().toUriString());
    }

    @PostMapping({"/login", "/callback"})
    public ResponseEntity<?> oauthLogin(@RequestBody OAuthLoginRequest request) {
        try {
            OAuthTokenVerificationService.VerifiedOAuthUser verifiedUser =
                    tokenVerificationService.verify(request);
            UserDetails user = userServices.findOrCreateOAuthUser(
                    verifiedUser.provider(),
                    verifiedUser.providerId(),
                    verifiedUser.email(),
                    verifiedUser.name(),
                    verifiedUser.avatarUrl()
            );
            Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                    user, null, user.getAuthorities()
            );
            List<String> roles = user.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList());
            String jwt = tokenProvider.generateToken(authentication, roles);

            Long userId = null;
            String role = roles.isEmpty() ? null : roles.get(0);
            if (user instanceof CustomUserDetails customUserDetails) {
                Users entity = customUserDetails.getUserDetails();
                userId = entity.getId();
                if (entity.getRoles() != null) {
                    role = entity.getRoles().getRoleName();
                }
            }
            if (userId != null
                    && GIT_PROVIDERS.contains(verifiedUser.provider())
                    && verifiedUser.accessToken() != null
                    && !verifiedUser.accessToken().isBlank()) {
                gitTokenStorageService.saveOAuthGitToken(userId, verifiedUser.accessToken());
            }
            return ResponseEntity.ok(new AuthResponse(jwt, userId, role));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        } catch (BadCredentialsException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", ex.getMessage()));
        }
    }
}