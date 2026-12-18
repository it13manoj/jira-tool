package com.prakalpa.api.services;

import com.prakalpa.api.models.UserGitConfig;
import com.prakalpa.api.repository.UserGitConfigRepository;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class GitTokenStorageService {

    private static final String SECRET_KEY = "Your32ByteLongSecretKeyHere!!!!!"; // 32 bytes for AES-256

    private final UserGitConfigRepository configRepository;

    public GitTokenStorageService(UserGitConfigRepository configRepository) {
        this.configRepository = configRepository;
    }

    public void saveOAuthGitToken(Long userId, String gitToken) {
        saveOAuthGitToken(userId, null, gitToken);
    }

    public void saveOAuthGitToken(Long userId, String provider, String gitToken) {
        if (userId == null || gitToken == null || gitToken.isBlank()) {
            return;
        }
        UserGitConfig config = getOrInitConfig(userId);
        String trimmedToken = gitToken.trim();
        if ("bitbucket".equalsIgnoreCase(provider)) {
            config.setEncryptedBitbucketToken(encrypt(trimmedToken));
            config.setBitbucketAuthType("oauth");
            if (isBlank(config.getBitbucketHostUrl())) {
                config.setBitbucketHostUrl("https://bitbucket.org");
            }
        }
        config.setEncryptedGitToken(encrypt(trimmedToken));
        if (provider != null && !provider.isBlank()) {
            config.setProvider(provider.trim().toLowerCase());
            config.setAuthType("oauth");
        }
        configRepository.save(config);
    }

    public UserGitConfig saveProviderToken(
            Long userId,
            String provider,
            String gitToken,
            String authType,
            String bitbucketTokenType,
            String gitUsername,
            String hostUrl,
            String repoPath) {
        UserGitConfig config = getOrInitConfig(userId);
        String normalizedProvider = (provider == null || provider.isBlank())
                ? "github"
                : provider.trim().toLowerCase();

        if ("bitbucket".equals(normalizedProvider)) {
            if (!isBlank(gitToken)) {
                config.setEncryptedBitbucketToken(encrypt(gitToken.trim()));
            }
            if (!isBlank(bitbucketTokenType)) {
                config.setBitbucketTokenType(bitbucketTokenType.trim().toLowerCase());
            } else if (isBlank(config.getBitbucketTokenType())) {
                config.setBitbucketTokenType("bearer");
            }
            if (gitUsername != null) {
                config.setBitbucketUsername(gitUsername.trim());
            }
            if (!isBlank(hostUrl)) {
                config.setBitbucketHostUrl(hostUrl.trim());
            } else if (isBlank(config.getBitbucketHostUrl())) {
                config.setBitbucketHostUrl("https://bitbucket.org");
            }
            if (!isBlank(authType)) {
                config.setBitbucketAuthType(authType.trim().toLowerCase());
            } else if (isBlank(config.getBitbucketAuthType())) {
                config.setBitbucketAuthType("pat");
            }
            if (!isBlank(repoPath)) {
                config.setBitbucketRepoPath(repoPath.trim());
            }
            if (isBlank(config.getEncryptedGitToken()) && !isBlank(gitToken)) {
                config.setEncryptedGitToken(encrypt(gitToken.trim()));
            }
            if (isBlank(config.getProvider())) {
                config.setProvider(isBlank(config.getRepoPath()) ? "bitbucket" : "github");
            }
        } else {
            if (!isBlank(gitToken)) {
                config.setEncryptedGitToken(encrypt(gitToken.trim()));
            }
            config.setProvider(normalizedProvider);
            if (!isBlank(authType)) {
                config.setAuthType(authType.trim().toLowerCase());
            }
            if (gitUsername != null) {
                config.setGitUsername(gitUsername.trim());
            }
            if (!isBlank(hostUrl)) {
                config.setHostUrl(hostUrl.trim());
            }
            if (!isBlank(repoPath)) {
                config.setRepoPath(repoPath.trim());
            }
        }

        return configRepository.save(config);
    }

    public Map<String, Object> toConfigMap(UserGitConfig entity) {
        String decryptedBitbucketToken = decrypt(entity.getEncryptedBitbucketToken());
        if (decryptedBitbucketToken.isBlank() && "bitbucket".equalsIgnoreCase(entity.getProvider())) {
            decryptedBitbucketToken = decrypt(entity.getEncryptedGitToken());
        }

        Map<String, Object> configMap = new LinkedHashMap<>();
        configMap.put("id", entity.getId());
        configMap.put("userId", entity.getUserId());
        configMap.put("repoPath", nonNull(entity.getRepoPath()));
        configMap.put("gitToken", decrypt(entity.getEncryptedGitToken()));
        configMap.put("geminiApiKey", decrypt(entity.getEncryptedGeminiApiKey()));
        configMap.put("provider", nonNull(entity.getProvider()));
        configMap.put("authType", nonNull(entity.getAuthType()));
        configMap.put("gitUsername", nonNull(entity.getGitUsername()));
        configMap.put("hostUrl", nonNull(entity.getHostUrl()));
        configMap.put("defaultBranch", nonNull(entity.getDefaultBranch()));
        configMap.put("bitbucketToken", decryptedBitbucketToken);
        configMap.put("hasBitbucketToken", !decryptedBitbucketToken.isBlank());
        configMap.put("bitbucketTokenType", nonNull(entity.getBitbucketTokenType()));
        configMap.put("bitbucketUsername", nonNull(entity.getBitbucketUsername()));
        configMap.put("bitbucketHostUrl", nonNull(entity.getBitbucketHostUrl()));
        configMap.put("bitbucketRepoPath", nonNull(entity.getBitbucketRepoPath()));
        configMap.put("bitbucketAuthType", nonNull(entity.getBitbucketAuthType()));
        String decryptedJiraToken = decrypt(entity.getEncryptedJiraApiToken());
        configMap.put("jiraSiteUrl", nonNull(entity.getJiraSiteUrl()));
        configMap.put("jiraEmail", nonNull(entity.getJiraEmail()));
        configMap.put("hasJiraApiToken", !decryptedJiraToken.isBlank());
        return configMap;
    }

    public UserGitConfig saveJiraConfig(Long userId, String siteUrl, String email, String apiToken) {
        UserGitConfig config = getOrInitConfig(userId);
        if (!isBlank(siteUrl)) {
            config.setJiraSiteUrl(siteUrl.trim());
        }
        if (!isBlank(email)) {
            config.setJiraEmail(email.trim());
        }
        if (!isBlank(apiToken)) {
            config.setEncryptedJiraApiToken(encrypt(apiToken.trim()));
        }
        return configRepository.save(config);
    }

    public Map<String, Object> getJiraConfig(Long userId) {
        if (userId == null) {
            return Map.of("jiraSiteUrl", "", "jiraEmail", "", "hasJiraApiToken", false, "jiraApiToken", "");
        }
        return configRepository.findByUserId(userId)
                .map(entity -> {
                    String token = decrypt(entity.getEncryptedJiraApiToken());
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("jiraSiteUrl", nonNull(entity.getJiraSiteUrl()));
                    map.put("jiraEmail", nonNull(entity.getJiraEmail()));
                    map.put("hasJiraApiToken", !token.isBlank());
                    map.put("jiraApiToken", token);
                    return map;
                })
                .orElseGet(() -> Map.of("jiraSiteUrl", "", "jiraEmail", "", "hasJiraApiToken", false, "jiraApiToken", ""));
    }

    private UserGitConfig getOrInitConfig(Long userId) {
        UserGitConfig config = configRepository.findByUserId(userId)
                .orElseGet(UserGitConfig::new);
        config.setUserId(userId);
        if (config.getRepoPath() == null) {
            config.setRepoPath("");
        }
        if (config.getEncryptedGitToken() == null) {
            config.setEncryptedGitToken("");
        }
        if (config.getEncryptedGeminiApiKey() == null) {
            config.setEncryptedGeminiApiKey("");
        }
        return config;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String nonNull(String value) {
        return value != null ? value : "";
    }

    public String encrypt(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        try {
            SecretKeySpec keySpec = new SecretKeySpec(SECRET_KEY.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher cipher = Cipher.getInstance("AES");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);

            byte[] encryptedBytes = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encryptedBytes);
        } catch (Exception e) {
            throw new RuntimeException("Error encrypting sensitive key", e);
        }
    }

    public String decrypt(String encryptedValue) {
        if (encryptedValue == null || encryptedValue.isBlank()) {
            return "";
        }
        try {
            SecretKeySpec keySpec = new SecretKeySpec(SECRET_KEY.getBytes(StandardCharsets.UTF_8), "AES");
            Cipher cipher = Cipher.getInstance("AES");
            cipher.init(Cipher.DECRYPT_MODE, keySpec);

            byte[] decodedBytes = Base64.getDecoder().decode(encryptedValue);
            byte[] decryptedBytes = cipher.doFinal(decodedBytes);

            return new String(decryptedBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return encryptedValue;
        }
    }
}
