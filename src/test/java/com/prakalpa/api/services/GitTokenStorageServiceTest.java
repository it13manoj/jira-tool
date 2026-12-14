package com.prakalpa.api.services;

import com.prakalpa.api.models.UserGitConfig;
import com.prakalpa.api.repository.UserGitConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GitTokenStorageServiceTest {

    @Mock
    private UserGitConfigRepository configRepository;

    private GitTokenStorageService storageService;

    @BeforeEach
    void setUp() {
        storageService = new GitTokenStorageService(configRepository);
    }

    @Test
    void savesAndUpdatesBitbucketTokenPerUserWithoutClobberingGithubConfig() {
        UserGitConfig existing = new UserGitConfig();
        existing.setId(10L);
        existing.setUserId(5L);
        existing.setProvider("github");
        existing.setRepoPath("owner/github-repo");
        existing.setEncryptedGitToken(storageService.encrypt("ghp_existing"));
        existing.setEncryptedGeminiApiKey(storageService.encrypt("gemini_key"));

        when(configRepository.findByUserId(5L)).thenReturn(Optional.of(existing));
        when(configRepository.save(any(UserGitConfig.class))).thenAnswer(inv -> inv.getArgument(0));

        UserGitConfig saved = storageService.saveProviderToken(
                5L,
                "bitbucket",
                "bb_token_v1",
                "pat",
                "basic",
                "manoj@example.com",
                "https://bitbucket.org",
                "my-ws/bb-repo"
        );

        Map<String, Object> map = storageService.toConfigMap(saved);
        assertEquals("ghp_existing", map.get("gitToken"));
        assertEquals("owner/github-repo", map.get("repoPath"));
        assertEquals("bb_token_v1", map.get("bitbucketToken"));
        assertEquals(true, map.get("hasBitbucketToken"));
        assertEquals("basic", map.get("bitbucketTokenType"));
        assertEquals("manoj@example.com", map.get("bitbucketUsername"));
        assertEquals("my-ws/bb-repo", map.get("bitbucketRepoPath"));

        // Update expired token
        UserGitConfig updated = storageService.saveProviderToken(
                5L,
                "bitbucket",
                "bb_token_v2_refreshed",
                "pat",
                "bearer",
                "my-ws",
                "https://bitbucket.org",
                ""
        );

        Map<String, Object> updatedMap = storageService.toConfigMap(updated);
        assertEquals("bb_token_v2_refreshed", updatedMap.get("bitbucketToken"));
        assertEquals("bearer", updatedMap.get("bitbucketTokenType"));
        assertEquals("my-ws", updatedMap.get("bitbucketUsername"));
        assertEquals("ghp_existing", updatedMap.get("gitToken"));
    }
}
