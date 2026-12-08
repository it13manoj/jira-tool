package com.prakalpa.api.controllers;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/auth/oauth")
public class OAuthAuthorizeController {

    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("google", "github");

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
}