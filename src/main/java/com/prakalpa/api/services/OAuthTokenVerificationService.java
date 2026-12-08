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

    public record VerifiedOAuthUser(String email, String name) {}

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String googleClientId;

    public OAuthTokenVerificationService(
            @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId) {
        this.restClient = RestClient.create();
        this.googleClientId = googleClientId;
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
            return new VerifiedOAuthUser(email, name);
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
            return new VerifiedOAuthUser(email, name);
        }

        throw new IllegalArgumentException("Google idToken or accessToken is required");
    }

    private VerifiedOAuthUser verifyGitHub(OAuthLoginRequest request) {
        if (isBlank(request.getAccessToken())) {
            throw new IllegalArgumentException("GitHub accessToken is required");
        }

        String token = request.getAccessToken().trim();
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
        return new VerifiedOAuthUser(email, name);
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
