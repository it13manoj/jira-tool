package com.prakalpa.api.services;

import com.prakalpa.api.models.UserGitConfig;
import com.prakalpa.api.repository.UserGitConfigRepository;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Service
public class GitTokenStorageService {

    private static final String SECRET_KEY = "Your32ByteLongSecretKeyHere!!!!!"; // 32 bytes for AES-256

    private final UserGitConfigRepository configRepository;

    public GitTokenStorageService(UserGitConfigRepository configRepository) {
        this.configRepository = configRepository;
    }

    public void saveOAuthGitToken(Long userId, String gitToken) {
        if (userId == null || gitToken == null || gitToken.isBlank()) {
            return;
        }
        UserGitConfig config = configRepository.findByUserId(userId)
                .orElseGet(UserGitConfig::new);
        config.setUserId(userId);
        if (config.getRepoPath() == null) {
            config.setRepoPath("");
        }
        if (config.getEncryptedGeminiApiKey() == null) {
            config.setEncryptedGeminiApiKey("");
        }
        config.setEncryptedGitToken(encrypt(gitToken.trim()));
        configRepository.save(config);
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
