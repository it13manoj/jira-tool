package com.prakalpa.api.config.oauth2;

import com.prakalpa.api.services.UserServices;
import com.prakalpa.api.config.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class OAuth2AuthenticationSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository;
    private final UserServices userService;
    private final JwtTokenProvider tokenProvider;

    @Value("#{'${app.oauth2.allowed-redirect-uris}'.split(',')}")
    private List<String> allowedRedirectUris;

    public OAuth2AuthenticationSuccessHandler(
            HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository,
            UserServices userService,
            JwtTokenProvider tokenProvider) {
        this.cookieAuthorizationRequestRepository = cookieAuthorizationRequestRepository;
        this.userService = userService;
        this.tokenProvider = tokenProvider;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String targetUrl = determineTargetUrl(request, response, authentication);

        if (response.isCommitted()) {
            return;
        }

        clearAuthenticationAttributes(request);
        cookieAuthorizationRequestRepository.removeAuthorizationRequestCookies(request, response);
        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) {
        String redirectUri = HttpCookieOAuth2AuthorizationRequestRepository
                .getCookie(request, HttpCookieOAuth2AuthorizationRequestRepository.REDIRECT_URI_PARAM_COOKIE_NAME)
                .map(Cookie::getValue)
                .orElseGet(this::fallbackRedirectUri);

        if (!isAuthorizedRedirectUri(redirectUri)) {
            redirectUri = fallbackRedirectUri();
        }

        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
        String email = oAuth2User.getAttribute("email");
        String name = oAuth2User.getAttribute("name");
        if (name == null) {
            name = oAuth2User.getAttribute("login"); // GitHub username fallback
        }
        if (email == null) {
            String login = oAuth2User.getAttribute("login");
            if (login == null || login.isBlank()) {
                throw new IllegalStateException("OAuth provider did not return an email address or login name");
            }
            email = login + "@users.noreply.github.com";
        }

        String provider = authentication instanceof OAuth2AuthenticationToken oauthToken
                ? oauthToken.getAuthorizedClientRegistrationId()
                : "OAUTH";
        Object rawId = oAuth2User.getAttribute("sub");
        if (rawId == null) {
            rawId = oAuth2User.getAttribute("id");
        }
        String providerId = rawId != null ? String.valueOf(rawId) : null;
        String avatarUrl = oAuth2User.getAttribute("picture");
        if (avatarUrl == null) {
            avatarUrl = oAuth2User.getAttribute("avatar_url");
        }

        UserDetails user = userService.findOrCreateOAuthUser(provider, providerId, email, name, avatarUrl);
        Authentication userAuthentication = UsernamePasswordAuthenticationToken.authenticated(
                user, null, user.getAuthorities());
        List<String> roles = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toList());
        String jwtToken = tokenProvider.generateToken(userAuthentication, roles);

        return UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("token", jwtToken)
                .build()
                .toUriString();
    }

    private boolean isAuthorizedRedirectUri(String uri) {
        try {
            URI clientRedirectUri = URI.create(uri);
            if (!clientRedirectUri.isAbsolute() || clientRedirectUri.getHost() == null) {
                return false;
            }
            return allowedRedirectUris.stream().anyMatch(allowed -> {
                URI authorizedURI = URI.create(allowed.trim());
                return authorizedURI.getHost() != null
                        && authorizedURI.getScheme().equalsIgnoreCase(clientRedirectUri.getScheme())
                        && authorizedURI.getHost().equalsIgnoreCase(clientRedirectUri.getHost())
                        && effectivePort(authorizedURI) == effectivePort(clientRedirectUri);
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