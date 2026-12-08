package com.prakalpa.api.controllers;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Set;

@RestController
public class OAuthLoginController {

    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("google", "github");

    @Value("${app.oauth.authorize-base-url}")
    private String authorizeBaseUrl;

    @Value("${app.oauth.default-redirect-uri}")
    private String defaultRedirectUri;

    /**
     * Triggers login:
     * GET http://localhost:9000/auth/login/google
     * GET http://localhost:9000/auth/login/github
     */
    @GetMapping("/auth/login/{provider}")
    public ResponseEntity<Void> startOAuthLogin(
            @PathVariable String provider,
            @RequestParam(required = false) String redirectUri) {

        String normalizedProvider = provider.toLowerCase();
        if (!SUPPORTED_PROVIDERS.contains(normalizedProvider)) {
            return ResponseEntity.badRequest().build();
        }

        String targetRedirectUri = (redirectUri != null && !redirectUri.isBlank())
                ? redirectUri
                : defaultRedirectUri;

        URI authorizeUri = UriComponentsBuilder
                .fromUriString(authorizeBaseUrl)
                .queryParam("provider", normalizedProvider)
                .queryParam("redirectUri", targetRedirectUri)
                .build()
                .encode()
                .toUri();

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(authorizeUri)
                .build();
    }

    /**
     * Handles redirect back to http://localhost:9000/ after OAuth completes
     */
    @GetMapping("/")
    public ResponseEntity<String> handleCallback(
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error) {

        if (error != null) {
            return ResponseEntity.badRequest().body("OAuth failed: " + error);
        }
        if (token != null) {
            return ResponseEntity.ok("Logged in via OAuth. Received token: " + token);
        }
        if (code != null) {
            return ResponseEntity.ok("Received authorization code: " + code);
        }
        return ResponseEntity.ok(
                "OAuth Demo Running on :9000. Try /auth/login/google or /auth/login/github"
        );
    }
}