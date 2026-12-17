package com.prakalpa.api.controllers;

import com.prakalpa.api.config.JwtTokenProvider;
import com.prakalpa.api.services.GitTokenStorageService;
import com.prakalpa.api.services.OAuthTokenVerificationService;
import com.prakalpa.api.services.UserServices;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class OAuthAuthorizeControllerTest {

    @Mock
    private OAuthTokenVerificationService tokenVerificationService;

    @Mock
    private UserServices userServices;

    @Mock
    private JwtTokenProvider tokenProvider;

    @Mock
    private GitTokenStorageService gitTokenStorageService;

    private OAuthAuthorizeController controller;

    @BeforeEach
    void setUp() {
        controller = new OAuthAuthorizeController(
                tokenVerificationService,
                userServices,
                tokenProvider,
                gitTokenStorageService
        );
        ReflectionTestUtils.setField(controller, "googleClientId", "815030125915-test.apps.googleusercontent.com");
        ReflectionTestUtils.setField(controller, "githubClientId", "Ov23liTest");
        ReflectionTestUtils.setField(controller, "gitlabClientId", "not-configured");
        ReflectionTestUtils.setField(controller, "bitbucketClientId", "");
        ReflectionTestUtils.setField(
                controller,
                "allowedRedirectUris",
                List.of("https://jira-mocha.vercel.app/", "http://localhost:9000/")
        );
    }

    @Test
    void returnsConfiguredPublicOAuthClientIdsWithoutPlaceholders() {
        Map<String, String> body = controller.getConfiguredOAuthClients().getBody();
        assertNotNull(body);
        assertEquals("815030125915-test.apps.googleusercontent.com", body.get("google"));
        assertEquals("Ov23liTest", body.get("github"));
        assertFalse(body.containsKey("gitlab"));
        assertFalse(body.containsKey("bitbucket"));
    }

    @Test
    void googleAuthorizeUsesAuthorizedFrontendRedirectUriDirectly() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.authorize("google", "https://jira-mocha.vercel.app/", response);

        String redirected = response.getRedirectedUrl();
        assertNotNull(redirected);
        assertTrue(redirected.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(redirected.contains("redirect_uri=https://jira-mocha.vercel.app/"));
        assertTrue(redirected.contains("prompt=select_account"));
    }

    @Test
    void googleAuthorizeRejectsUntrustedRedirectUriToBackendCallbackFallback() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.authorize("google", "https://evil.example.com/", response);

        String redirected = response.getRedirectedUrl();
        assertNotNull(redirected);
        assertTrue(redirected.startsWith("/api/v1/auth/oauth/authorization/google"));
    }
}
