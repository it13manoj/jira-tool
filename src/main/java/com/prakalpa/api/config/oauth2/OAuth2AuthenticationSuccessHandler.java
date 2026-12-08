package com.prakalpa.api.config.oauth2;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.List;

@Component
public class OAuth2AuthenticationSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository;
    // Inject your existing JwtService / JwtUtil and UserService here:
    // private final JwtService jwtService;
    // private final UserService userService;

    @Value("#{'${app.oauth2.allowed-redirect-uris}'.split(',')}")
    private List<String> allowedRedirectUris;

    public OAuth2AuthenticationSuccessHandler(
            HttpCookieOAuth2AuthorizationRequestRepository cookieAuthorizationRequestRepository) {
        this.cookieAuthorizationRequestRepository = cookieAuthorizationRequestRepository;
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
                .orElse("https://jira-mocha.vercel.app/");

        if (!isAuthorizedRedirectUri(redirectUri)) {
            throw new IllegalArgumentException("Unauthorized Redirect URI: " + redirectUri);
        }

        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
        String email = oAuth2User.getAttribute("email");
        String name = oAuth2User.getAttribute("name");
        if (email == null) {
            // GitHub fallback if primary email is private
            email = oAuth2User.getAttribute("login") + "@users.noreply.github.com";
        }

        // 1. Find or create user in your DB using email & name:
        // UserDetails user = userService.findOrCreateOAuthUser(email, name);
        // 2. Generate your standard JWT token:
        // String jwtToken = jwtService.generateToken(user);
        String jwtToken = "REPLACE_WITH_YOUR_JWT_SERVICE_TOKEN";

        return UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("token", jwtToken)
                .build()
                .toUriString();
    }

    private boolean isAuthorizedRedirectUri(String uri) {
        URI clientRedirectUri = URI.create(uri);
        return allowedRedirectUris.stream().anyMatch(allowed -> {
            URI authorizedURI = URI.create(allowed.trim());
            return authorizedURI.getHost().equalsIgnoreCase(clientRedirectUri.getHost())
                    && authorizedURI.getPort() == clientRedirectUri.getPort();
        });
    }
}