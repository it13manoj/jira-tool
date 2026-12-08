package com.prakalpa.api.services;

import com.prakalpa.api.dto.OAuthLoginRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

@Service
public class OAuthTokenVerificationService {

    public record VerifiedOAuthUser(String provider, String providerId, String email, String name, String avatarUrl) {}

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String googleClientId;
    private final String githubClientId;
    private final String githubClientSecret;

    public OAuthTokenVerificationService(
            @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId,
            @Value("${spring.security.oauth2.client.registration.github.client-id:}") String githubClientId,
            @Value("${spring.security.oauth2.client.registration.github.client-secret:}") String githubClientSecret) {
        this.restClient = RestClient.create();
        this.googleClientId = googleClientId;
        this.githubClientId = githubClientId;
        this.githubClientSecret = githubClientSecret;
    }

    public VerifiedOAuthUser verify(OAuthLoginRequest request) {
        if (request == null || isBlank(request.getProvider())) {
            throw new IllegalArgumentException("OAuth provider is required");
        }

        String provider = request.getProvider().trim().toLowerCase();
        return switch (provider) {
            case "google" -> verifyGoogle(request);
            case "github" -> verifyGitHub(request);
            default -> throw new IllegalArgumentException("Unsupported OAuth provider: " + request.getProvider());
        };
    }

    private VerifiedOAuthUser verifyGoogle(OAuthLoginRequest request) {
        if (!isBlank(request.getIdToken())) {
            Map<String, Object> tokenInfo = fetchMap(
                    "https://oauth2.googleapis.com/tokeninfo?id_token=" + request.getIdToken().trim(),
                    null
            );

            Object emailVerified = tokenInfo.get("email_verified");
            if (!"true".equalsIgnoreCase(String.valueOf(emailVerified))) {
                throw new BadCredentialsException("Google email is not verified");
            }

            String aud = stringValue(tokenInfo.get("aud"));
            if (!isBlank(googleClientId) && !googleClientId.equals(aud)) {
                throw new BadCredentialsException("Google token audience mismatch");
            }
            if (!isBlank(request.getClientId()) && !request.getClientId().trim().equals(aud)) {
                throw new BadCredentialsException("Google token clientId mismatch");
            }

            String email = stringValue(tokenInfo.get("email"));
            if (isBlank(email)) {
                throw new BadCredentialsException("Google token did not include an email");
            }
            String name = stringValue(tokenInfo.get("name"));
            if (isBlank(name)) {
                name = email;
            }
            String providerId = stringValue(tokenInfo.get("sub"));
            String avatarUrl = stringValue(tokenInfo.get("picture"));
            return new VerifiedOAuthUser("GOOGLE", providerId, email, name, avatarUrl);
        }

        if (!isBlank(request.getAccessToken())) {
            Map<String, Object> userInfo = fetchMap(
                    "https://www.googleapis.com/oauth2/v3/userinfo",
                    request.getAccessToken().trim()
            );
            String email = stringValue(userInfo.get("email"));
            if (isBlank(email)) {
                throw new BadCredentialsException("Google userinfo did not include an email");
            }
            String name = stringValue(userInfo.get("name"));
            if (isBlank(name)) {
                name = email;
            }
            String providerId = stringValue(userInfo.get("sub"));
            String avatarUrl = stringValue(userInfo.get("picture"));
            return new VerifiedOAuthUser("GOOGLE", providerId, email, name, avatarUrl);
        }

        throw new IllegalArgumentException("Google idToken or accessToken is required");
    }

    private VerifiedOAuthUser verifyGitHub(OAuthLoginRequest request) {
        String token = isBlank(request.getAccessToken()) ? null : request.getAccessToken().trim();
        if (token == null && !isBlank(request.getCode())) {
            token = exchangeGitHubCode(request.getCode().trim(), request.getRedirectUri());
        }
        if (isBlank(token)) {
            throw new IllegalArgumentException("GitHub accessToken or code is required");
        }
        Map<String, Object> userInfo = fetchMap("https://api.github.com/user", token);
        String login = stringValue(userInfo.get("login"));
        String name = stringValue(userInfo.get("name"));
        if (isBlank(name)) {
            name = login;
        }

        String email = stringValue(userInfo.get("email"));
        if (isBlank(email)) {
            email = fetchGitHubPrimaryEmail(token);
        }
        if (isBlank(email)) {
            if (isBlank(login)) {
                throw new BadCredentialsException("GitHub user did not include an email or login");
            }
            email = login + "@users.noreply.github.com";
        }
        if (isBlank(name)) {
            name = email;
        }
        String providerId = stringValue(userInfo.get("id"));
        String avatarUrl = stringValue(userInfo.get("avatar_url"));
        return new VerifiedOAuthUser("GITHUB", providerId, email, name, avatarUrl);
    }

    private String exchangeGitHubCode(String code, String redirectUri) {
        if (isBlank(githubClientId) || isBlank(githubClientSecret)) {
            throw new IllegalStateException("GitHub OAuth client credentials are not configured");
        }

        try {
            Map<String, String> payload = new java.util.HashMap<>();
            payload.put("client_id", githubClientId);
            payload.put("client_secret", githubClientSecret);
            payload.put("code", code);
            if (!isBlank(redirectUri)) {
                payload.put("redirect_uri", redirectUri.trim());
            }

            Map<String, Object> tokenResponse = restClient.post()
                    .uri("https://github.com/login/oauth/access_token")
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .body(payload)
                    .retrieve()
                    .body(MAP_TYPE);

            String accessToken = tokenResponse == null ? null : stringValue(tokenResponse.get("access_token"));
            if (isBlank(accessToken)) {
                throw new BadCredentialsException("GitHub code exchange did not return an access token");
            }
            return accessToken;
        } catch (RestClientException ex) {
            throw new BadCredentialsException("Failed to exchange GitHub OAuth code", ex);
        }
    }

    private String fetchGitHubPrimaryEmail(String accessToken) {
        try {
            List<Map<String, Object>> emails = restClient.get()
                    .uri("https://api.github.com/user/emails")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header(HttpHeaders.ACCEPT, "application/vnd.github+json")
                    .retrieve()
                    .body(LIST_MAP_TYPE);

            if (emails == null) {
                return null;
            }
            return emails.stream()
                    .filter(entry -> Boolean.TRUE.equals(entry.get("primary"))
                            && Boolean.TRUE.equals(entry.get("verified")))
                    .map(entry -> stringValue(entry.get("email")))
                    .filter(email -> !isBlank(email))
                    .findFirst()
                    .orElse(null);
        } catch (RestClientException ex) {
            return null;
        }
    }

    private Map<String, Object> fetchMap(String url, String bearerToken) {
        try {
            RestClient.RequestHeadersSpec<?> spec = restClient.get().uri(url);
            if (!isBlank(bearerToken)) {
                spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
            }
            Map<String, Object> body = spec.retrieve().body(MAP_TYPE);
            if (body == null || body.isEmpty()) {
                throw new BadCredentialsException("Empty response from OAuth provider");
            }
            return body;
        } catch (RestClientException ex) {
            throw new BadCredentialsException("Failed to verify OAuth token with provider", ex);
        }
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
