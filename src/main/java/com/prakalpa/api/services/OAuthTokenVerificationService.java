package com.prakalpa.api.services;

import com.prakalpa.api.dto.OAuthLoginRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Service
public class OAuthTokenVerificationService {

    public record VerifiedOAuthUser(
            String provider,
            String providerId,
            String email,
            String name,
            String avatarUrl,
            String accessToken) {}

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String googleClientId;
    private final String googleClientSecret;
    private final String githubClientId;
    private final String githubClientSecret;
    private final String bitbucketClientId;
    private final String bitbucketClientSecret;
    private final String gitlabClientId;
    private final String gitlabClientSecret;

    public OAuthTokenVerificationService(
            @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId,
            @Value("${spring.security.oauth2.client.registration.google.client-secret:}") String googleClientSecret,
            @Value("${spring.security.oauth2.client.registration.github.client-id:}") String githubClientId,
            @Value("${spring.security.oauth2.client.registration.github.client-secret:}") String githubClientSecret,
            @Value("${spring.security.oauth2.client.registration.bitbucket.client-id:}") String bitbucketClientId,
            @Value("${spring.security.oauth2.client.registration.bitbucket.client-secret:}") String bitbucketClientSecret,
            @Value("${spring.security.oauth2.client.registration.gitlab.client-id:}") String gitlabClientId,
            @Value("${spring.security.oauth2.client.registration.gitlab.client-secret:}") String gitlabClientSecret) {
        this.restClient = RestClient.create();
        this.googleClientId = googleClientId;
        this.googleClientSecret = googleClientSecret;
        this.githubClientId = githubClientId;
        this.githubClientSecret = githubClientSecret;
        this.bitbucketClientId = bitbucketClientId;
        this.bitbucketClientSecret = bitbucketClientSecret;
        this.gitlabClientId = gitlabClientId;
        this.gitlabClientSecret = gitlabClientSecret;
    }

    public VerifiedOAuthUser verify(OAuthLoginRequest request) {
        if (request == null || isBlank(request.getProvider())) {
            throw new IllegalArgumentException("OAuth provider is required");
        }

        String provider = request.getProvider().trim().toLowerCase();
        return switch (provider) {
            case "google" -> verifyGoogle(request);
            case "github" -> verifyGitHub(request);
            case "bitbucket" -> verifyBitbucket(request);
            case "gitlab" -> verifyGitLab(request);
            default -> throw new IllegalArgumentException("Unsupported OAuth provider: " + request.getProvider());
        };
    }

    private VerifiedOAuthUser verifyGoogle(OAuthLoginRequest request) {
        String idToken = isBlank(request.getIdToken()) ? null : request.getIdToken().trim();
        String accessToken = isBlank(request.getAccessToken()) ? null : request.getAccessToken().trim();

        if (idToken == null && accessToken == null && !isBlank(request.getCode())) {
            Map<String, Object> exchanged = exchangeGoogleCode(
                    request.getCode().trim(),
                    request.getRedirectUri(),
                    request.getClientId()
            );
            idToken = stringValue(exchanged.get("id_token"));
            accessToken = stringValue(exchanged.get("access_token"));
        }

        if (!isBlank(idToken)) {
            Map<String, Object> tokenInfo = fetchMap(
                    "https://oauth2.googleapis.com/tokeninfo?id_token=" + idToken,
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
            return new VerifiedOAuthUser("GOOGLE", providerId, email, name, avatarUrl, accessToken);
        }

        if (!isBlank(accessToken)) {
            Map<String, Object> userInfo = fetchMap(
                    "https://www.googleapis.com/oauth2/v3/userinfo",
                    accessToken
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
            return new VerifiedOAuthUser("GOOGLE", providerId, email, name, avatarUrl, accessToken);
        }

        throw new IllegalArgumentException("Google idToken, accessToken, or code is required");
    }

    private Map<String, Object> exchangeGoogleCode(String code, String redirectUri, String clientIdOverride) {
        String clientId = !isBlank(clientIdOverride) ? clientIdOverride.trim() : googleClientId;
        if (isBlank(clientId) || isBlank(googleClientSecret)) {
            throw new IllegalStateException("Google OAuth client credentials are not configured");
        }
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("client_id", clientId);
            form.add("client_secret", googleClientSecret);
            form.add("code", code);
            form.add("grant_type", "authorization_code");
            if (!isBlank(redirectUri)) {
                form.add("redirect_uri", redirectUri.trim());
            }

            Map<String, Object> tokenResponse = restClient.post()
                    .uri("https://oauth2.googleapis.com/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(MAP_TYPE);

            if (tokenResponse == null || (isBlank(stringValue(tokenResponse.get("id_token")))
                    && isBlank(stringValue(tokenResponse.get("access_token"))))) {
                throw new BadCredentialsException("Google code exchange did not return a token");
            }
            return tokenResponse;
        } catch (RestClientException ex) {
            throw new BadCredentialsException("Failed to exchange Google OAuth code", ex);
        }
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
        return new VerifiedOAuthUser("GITHUB", providerId, email, name, avatarUrl, token);
    }

    private VerifiedOAuthUser verifyBitbucket(OAuthLoginRequest request) {
        String token = isBlank(request.getAccessToken()) ? null : request.getAccessToken().trim();
        if (token == null && !isBlank(request.getCode())) {
            token = exchangeBitbucketCode(request.getCode().trim(), request.getRedirectUri(), request.getClientId());
        }
        if (isBlank(token)) {
            throw new IllegalArgumentException("Bitbucket accessToken or code is required");
        }

        Map<String, Object> userInfo = fetchMap("https://api.bitbucket.org/2.0/user", token);
        String username = stringValue(userInfo.get("username"));
        String name = stringValue(userInfo.get("display_name"));
        if (isBlank(name)) {
            name = username;
        }
        String providerId = stringValue(userInfo.get("account_id"));
        if (isBlank(providerId)) {
            providerId = stringValue(userInfo.get("uuid"));
        }

        String avatarUrl = null;
        Object linksObj = userInfo.get("links");
        if (linksObj instanceof Map<?, ?> links && links.get("avatar") instanceof Map<?, ?> avatar) {
            avatarUrl = stringValue(avatar.get("href"));
        }

        String email = fetchBitbucketPrimaryEmail(token);
        if (isBlank(email)) {
            if (isBlank(username)) {
                throw new BadCredentialsException("Bitbucket user did not include an email or username");
            }
            email = username + "@users.noreply.bitbucket.org";
        }
        if (isBlank(name)) {
            name = email;
        }
        return new VerifiedOAuthUser("BITBUCKET", providerId, email, name, avatarUrl, token);
    }

    private VerifiedOAuthUser verifyGitLab(OAuthLoginRequest request) {
        String token = isBlank(request.getAccessToken()) ? null : request.getAccessToken().trim();
        if (token == null && !isBlank(request.getCode())) {
            token = exchangeGitLabCode(request.getCode().trim(), request.getRedirectUri(), request.getClientId());
        }
        if (isBlank(token)) {
            throw new IllegalArgumentException("GitLab accessToken or code is required");
        }

        Map<String, Object> userInfo = fetchMap("https://gitlab.com/api/v4/user", token);
        String providerId = stringValue(userInfo.get("id"));
        String username = stringValue(userInfo.get("username"));
        String name = stringValue(userInfo.get("name"));
        if (isBlank(name)) {
            name = username;
        }
        String email = stringValue(userInfo.get("email"));
        if (isBlank(email)) {
            if (isBlank(username)) {
                throw new BadCredentialsException("GitLab user did not include an email or username");
            }
            email = username + "@users.noreply.gitlab.com";
        }
        if (isBlank(name)) {
            name = email;
        }
        String avatarUrl = stringValue(userInfo.get("avatar_url"));
        return new VerifiedOAuthUser("GITLAB", providerId, email, name, avatarUrl, token);
    }

    private String exchangeBitbucketCode(String code, String redirectUri, String clientIdOverride) {
        String clientId = !isBlank(clientIdOverride) ? clientIdOverride.trim() : bitbucketClientId;
        if (isBlank(clientId) || "not-configured".equals(clientId)
                || isBlank(bitbucketClientSecret) || "not-configured".equals(bitbucketClientSecret)) {
            throw new IllegalStateException("Bitbucket OAuth client credentials are not configured");
        }
        try {
            String basicAuth = Base64.getEncoder().encodeToString(
                    (clientId + ":" + bitbucketClientSecret).getBytes(StandardCharsets.UTF_8)
            );
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            if (!isBlank(redirectUri)) {
                form.add("redirect_uri", redirectUri.trim());
            }

            Map<String, Object> tokenResponse = restClient.post()
                    .uri("https://bitbucket.org/site/oauth2/access_token")
                    .header(HttpHeaders.AUTHORIZATION, "Basic " + basicAuth)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(MAP_TYPE);

            String accessToken = tokenResponse == null ? null : stringValue(tokenResponse.get("access_token"));
            if (isBlank(accessToken)) {
                throw new BadCredentialsException("Bitbucket code exchange did not return an access token");
            }
            return accessToken;
        } catch (RestClientException ex) {
            throw new BadCredentialsException("Failed to exchange Bitbucket OAuth code", ex);
        }
    }

    private String exchangeGitLabCode(String code, String redirectUri, String clientIdOverride) {
        String clientId = !isBlank(clientIdOverride) ? clientIdOverride.trim() : gitlabClientId;
        if (isBlank(clientId) || "not-configured".equals(clientId)
                || isBlank(gitlabClientSecret) || "not-configured".equals(gitlabClientSecret)) {
            throw new IllegalStateException("GitLab OAuth client credentials are not configured");
        }
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("client_id", clientId);
            form.add("client_secret", gitlabClientSecret);
            form.add("code", code);
            form.add("grant_type", "authorization_code");
            if (!isBlank(redirectUri)) {
                form.add("redirect_uri", redirectUri.trim());
            }

            Map<String, Object> tokenResponse = restClient.post()
                    .uri("https://gitlab.com/oauth/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(MAP_TYPE);

            String accessToken = tokenResponse == null ? null : stringValue(tokenResponse.get("access_token"));
            if (isBlank(accessToken)) {
                throw new BadCredentialsException("GitLab code exchange did not return an access token");
            }
            return accessToken;
        } catch (RestClientException ex) {
            throw new BadCredentialsException("Failed to exchange GitLab OAuth code", ex);
        }
    }

    private String fetchBitbucketPrimaryEmail(String accessToken) {
        try {
            Map<String, Object> response = fetchMap("https://api.bitbucket.org/2.0/user/emails", accessToken);
            Object valuesObj = response.get("values");
            if (!(valuesObj instanceof List<?> values)) {
                return null;
            }
            for (Object item : values) {
                if (item instanceof Map<?, ?> entry
                        && Boolean.TRUE.equals(entry.get("is_primary"))
                        && Boolean.TRUE.equals(entry.get("is_confirmed"))) {
                    String email = stringValue(entry.get("email"));
                    if (!isBlank(email)) {
                        return email;
                    }
                }
            }
            for (Object item : values) {
                if (item instanceof Map<?, ?> entry) {
                    String email = stringValue(entry.get("email"));
                    if (!isBlank(email)) {
                        return email;
                    }
                }
            }
            return null;
        } catch (RuntimeException ex) {
            return null;
        }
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
