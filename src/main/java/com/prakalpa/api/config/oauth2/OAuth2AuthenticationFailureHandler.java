package com.prakalpa.api.config.oauth2;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.List;

@Component
public class OAuth2AuthenticationFailureHandler extends SimpleUrlAuthenticationFailureHandler {

    private final HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository;
    private final List<String> allowedRedirectUris;

    public OAuth2AuthenticationFailureHandler(
            HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository,
            @Value("#{'${app.oauth2.allowed-redirect-uris}'.split(',')}")
            List<String> allowedRedirectUris) {
        this.cookieAuthorizationRequestRepository = cookieAuthorizationRequestRepository;
        this.allowedRedirectUris = allowedRedirectUris;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request,
                                        HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String targetUrl = HttpCookieOAuth2AuthorizationRequestRepository
                .getCookie(request, HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME)
                .map(Cookie::getValue)
                .orElseGet(this::fallbackRedirectUri);

        if (!isAuthorizedRedirectUri(targetUrl)) {
            targetUrl = fallbackRedirectUri();
        }
        targetUrl = UriComponentsBuilder.fromUriString(targetUrl)
                .queryParam("error", "OAuth authentication failed")
                .build()
                .toUriString();

        cookieAuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);
        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }

    private boolean isAuthorizedRedirectUri(String uri) {
        try {
            URI clientRedirectUri = URI.create(uri);
            if (!clientRedirectUri.isAbsolute() || clientRedirectUri.getHost() == null) {
                return false;
            }
            return allowedRedirectUris.stream().anyMatch(allowed -> {
                URI authorizedUri = URI.create(allowed.trim());
                return authorizedUri.getHost() != null
                        && authorizedUri.getScheme().equalsIgnoreCase(clientRedirectUri.getScheme())
                        && authorizedUri.getHost().equalsIgnoreCase(clientRedirectUri.getHost())
                        && effectivePort(authorizedUri) == effectivePort(clientRedirectUri);
            });
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private String fallbackRedirectUri() {
        return allowedRedirectUris.stream()
                .map(String::trim)
                .filter(this::isAuthorizedRedirectUri)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No valid OAuth redirect URI is configured"));
    }
}