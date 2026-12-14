package com.prakalpa.api.services;

import com.prakalpa.api.models.FetchRepositoriesRequest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class GitRepositoryService {

    private final RestClient restClient;

    public GitRepositoryService() {
        this.restClient = RestClient.create();
    }

    public List<?> fetchRepositories(FetchRepositoriesRequest request) {
        String provider = request.getProvider() != null ? request.getProvider().trim().toLowerCase() : "github";
        if ("bitbucket".equals(provider)) {
            return fetchBitbucketRepositories(request);
        }
        if ("gitlab".equals(provider)) {
            return fetchGitlabRepositories(request);
        }
        return fetchGithubRepositories(request);
    }

    private List<?> fetchGithubRepositories(FetchRepositoriesRequest request) {
        String rawBaseUrl = request.getHostUrl() != null ? request.getHostUrl().replaceAll("/+$", "") : "https://github.com";
        String apiBaseUrl = rawBaseUrl.contains("github.com") ? "https://api.github.com" : rawBaseUrl + "/api/v3";
        String token = request.getGitToken();
        String url = String.format("%s/user/repos?type=all&sort=updated&per_page=100", apiBaseUrl);

        try {
            return restClient.get()
                    .uri(url)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "SpringBoot-GitRepositoryService")
                    .retrieve()
                    .body(List.class);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                throw new RuntimeException("GitHub Authentication Error (" + e.getStatusCode() + "): " + e.getResponseBodyAsString(), e);
            }
            throw new RuntimeException("GitHub API Error [" + e.getStatusCode() + "]: " + e.getResponseBodyAsString(), e);
        }
    }

    private List<?> fetchGitlabRepositories(FetchRepositoriesRequest request) {
        String rawBaseUrl = (request.getHostUrl() != null && !request.getHostUrl().isBlank())
                ? request.getHostUrl().trim().replaceAll("/+$", "")
                : "https://gitlab.com";
        String url = rawBaseUrl + "/api/v4/projects?membership=true&per_page=100&order_by=last_activity_at";

        try {
            return restClient.get()
                    .uri(url)
                    .header("Authorization", "Bearer " + request.getGitToken())
                    .retrieve()
                    .body(List.class);
        } catch (HttpClientErrorException e) {
            throw new RuntimeException("GitLab API Error [" + e.getStatusCode() + "]: " + e.getResponseBodyAsString(), e);
        }
    }

    private List<?> fetchBitbucketRepositories(FetchRepositoriesRequest request) {
        String token = request.getGitToken() != null ? request.getGitToken().trim() : "";
        String authHeader = buildBitbucketAuthHeader(token, request.getGitUsername(), request.getBitbucketTokenType());
        String rawBaseUrl = (request.getHostUrl() != null && !request.getHostUrl().isBlank())
                ? request.getHostUrl().trim().replaceAll("/+$", "")
                : "https://bitbucket.org";

        if (!rawBaseUrl.toLowerCase().contains("bitbucket.org")) {
            try {
                Map<String, Object> body = fetchBitbucketMap(rawBaseUrl + "/rest/api/1.0/repos?limit=100", authHeader);
                Object values = body != null ? body.get("values") : null;
                return values instanceof List<?> list ? list : List.of();
            } catch (HttpClientErrorException e) {
                throw new RuntimeException("Bitbucket Server API Error [" + e.getStatusCode() + "]: " + e.getResponseBodyAsString(), e);
            }
        }

        try {
            Map<String, Object> memberBody = fetchBitbucketMap(
                    "https://api.bitbucket.org/2.0/repositories?role=member&pagelen=50&sort=-updated_on",
                    authHeader
            );
            if (memberBody != null && memberBody.get("values") instanceof List<?> values) {
                return values;
            }
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                throw new RuntimeException("Bitbucket Authentication Error (401): Check your token, username, or email.", e);
            }
        }

        Set<String> candidateWorkspaces = new LinkedHashSet<>();
        String parsedRepoPath = sanitizeBitbucketTarget(request.getRepoPath());
        String parsedUserInput = sanitizeBitbucketTarget(request.getGitUsername());

        if (parsedUserInput != null && !parsedUserInput.isBlank() && !parsedUserInput.contains("@")) {
            if (parsedUserInput.contains("/")) {
                String[] parts = parsedUserInput.split("/");
                if (parts.length >= 1 && !parts[0].isBlank()) {
                    candidateWorkspaces.add(parts[0]);
                }
                if (parsedRepoPath == null || parsedRepoPath.isBlank()) {
                    parsedRepoPath = parts.length >= 2 ? parts[0] + "/" + parts[1] : parsedUserInput;
                }
            } else {
                candidateWorkspaces.add(parsedUserInput);
            }
        }
        if (parsedRepoPath != null && parsedRepoPath.contains("/")) {
            String ws = parsedRepoPath.split("/")[0];
            if (!ws.isBlank()) {
                candidateWorkspaces.add(ws);
            }
        }

        if (candidateWorkspaces.isEmpty()) {
            collectWorkspacesFromEndpoint("https://api.bitbucket.org/2.0/workspaces?pagelen=20", authHeader, candidateWorkspaces);
            collectWorkspacesFromEndpoint("https://api.bitbucket.org/2.0/user/workspaces?pagelen=20", authHeader, candidateWorkspaces);
            collectWorkspacesFromEndpoint("https://api.bitbucket.org/2.0/user/permissions/workspaces?pagelen=20", authHeader, candidateWorkspaces);
        }

        Map<String, Map<String, Object>> collected = new LinkedHashMap<>();
        int lastStatus = 404;
        for (String workspace : candidateWorkspaces) {
            try {
                Map<String, Object> wsRepos = fetchBitbucketMap(
                        "https://api.bitbucket.org/2.0/repositories/" + workspace + "?pagelen=50&sort=-updated_on",
                        authHeader
                );
                if (wsRepos != null && wsRepos.get("values") instanceof List<?> values) {
                    for (Object item : values) {
                        if (item instanceof Map<?, ?> rawMap) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> repoMap = (Map<String, Object>) rawMap;
                            String key = String.valueOf(repoMap.getOrDefault("full_name", repoMap.getOrDefault("slug", "")));
                            if (!key.isBlank()) {
                                collected.putIfAbsent(key, repoMap);
                            }
                        }
                    }
                }
            } catch (HttpClientErrorException e) {
                lastStatus = e.getStatusCode().value();
            }
        }

        if (!collected.isEmpty()) {
            return new ArrayList<>(collected.values());
        }

        if (parsedRepoPath != null && parsedRepoPath.contains("/")) {
            String[] parts = parsedRepoPath.split("/");
            if (parts.length >= 2) {
                String directRepoPath = parts[0] + "/" + parts[1];
                try {
                    Map<String, Object> singleRepo = fetchBitbucketMap(
                            "https://api.bitbucket.org/2.0/repositories/" + directRepoPath,
                            authHeader
                    );
                    if (singleRepo != null) {
                        return List.of(singleRepo);
                    }
                } catch (HttpClientErrorException e) {
                    lastStatus = e.getStatusCode().value();
                }
            }
        }

        throw new RuntimeException(
                "Bitbucket API returned " + lastStatus + " while loading repositories. Enter your Bitbucket Workspace Slug or workspace/repo path."
        );
    }

    private void collectWorkspacesFromEndpoint(String url, String authHeader, Set<String> out) {
        try {
            Map<String, Object> body = fetchBitbucketMap(url, authHeader);
            if (body != null && body.get("values") instanceof List<?> values) {
                for (Object item : values) {
                    if (item instanceof Map<?, ?> map) {
                        Object slug = map.get("slug");
                        if (slug == null && map.get("workspace") instanceof Map<?, ?> nestedWs) {
                            slug = nestedWs.get("slug");
                        }
                        if (slug != null && !String.valueOf(slug).isBlank()) {
                            out.add(String.valueOf(slug).trim());
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Try remaining Bitbucket discovery endpoints
        }
    }

    private Map<String, Object> fetchBitbucketMap(String url, String authHeader) {
        return restClient.get()
                .uri(url)
                .header("Authorization", authHeader)
                .header("Accept", "application/json")
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});
    }

    private static String buildBitbucketAuthHeader(String token, String username, String tokenType) {
        if ("basic".equalsIgnoreCase(tokenType) && username != null && !username.isBlank()) {
            String raw = username.trim() + ":" + token;
            return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }
        return "Bearer " + token;
    }

    private static String sanitizeBitbucketTarget(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String trimmed = value.trim();
        trimmed = trimmed.replaceFirst("^https?://(?:[^@/]+@)?bitbucket\\.org/", "");
        trimmed = trimmed.replaceFirst("\\.git$", "");
        return trimmed.replaceAll("^/+|/+$", "");
    }
}