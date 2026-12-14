package com.prakalpa.api.controllers;

import com.prakalpa.api.config.RoleConstants;
import com.prakalpa.api.models.CreateBranchRequest;
import com.prakalpa.api.models.FetchRepositoriesRequest;
import com.prakalpa.api.models.FetchTreeRequest;
import com.prakalpa.api.models.FileRequest;
import com.prakalpa.api.services.GitBranchService;
import com.prakalpa.api.services.GitFileService;
import com.prakalpa.api.services.GitRepositoryService;
import com.prakalpa.api.services.GitTreeService;
import org.kohsuke.github.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/v1/users/git")
@CrossOrigin(origins = "*")
public class GitPortalController {
    @Autowired
    private GitBranchService gitBranchService;

    @Autowired
    private GitRepositoryService gitRepositoryService;

    @Autowired
    private GitTreeService gitTreeService;

    @Autowired
    private GitFileService gitFileService;

    // Single constructor injecting both dependencies
    public GitPortalController(
            GitBranchService gitBranchService,
            GitRepositoryService gitRepositoryService,
            GitTreeService gitTreeService, GitFileService gitFileService) {
        this.gitBranchService = gitBranchService;
        this.gitRepositoryService = gitRepositoryService;
        this.gitTreeService = gitTreeService;
        this.gitFileService= gitFileService;
    }

    // 1. Connect & Verify Git Token
    @PreAuthorize(RoleConstants.HAS_INTEGRATION_ACCESS)
    @PostMapping("/test-connection")
    public ResponseEntity<Map<String, Object>> testConnection(@RequestBody Map<String, String> request) {
        String provider = request.getOrDefault("provider", "github").trim().toLowerCase();
        String gitToken = request.get("gitToken");
        try {
            if ("bitbucket".equals(provider)) {
                String authHeader = buildBitbucketAuthHeader(
                        gitToken,
                        request.get("gitUsername"),
                        request.get("bitbucketTokenType")
                );
                Map<String, Object> user = RestClient.create().get()
                        .uri("https://api.bitbucket.org/2.0/user")
                        .header("Authorization", authHeader)
                        .header("Accept", "application/json")
                        .retrieve()
                        .body(new ParameterizedTypeReference<Map<String, Object>>() {});
                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "user", user != null ? String.valueOf(user.getOrDefault("username", "bitbucket")) : "bitbucket"
                ));
            }
            if ("gitlab".equals(provider)) {
                String hostUrl = request.getOrDefault("hostUrl", "https://gitlab.com").replaceAll("/+$", "");
                Map<String, Object> user = RestClient.create().get()
                        .uri(hostUrl + "/api/v4/user")
                        .header("Authorization", "Bearer " + gitToken)
                        .retrieve()
                        .body(new ParameterizedTypeReference<Map<String, Object>>() {});
                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "user", user != null ? String.valueOf(user.getOrDefault("username", "gitlab")) : "gitlab"
                ));
            }
            GitHub github = new GitHubBuilder().withOAuthToken(gitToken).build();
            GHMyself user = github.getMyself();
            return ResponseEntity.ok(Map.of("success", true, "user", user.getLogin()));
        } catch (Exception e) {
            return ResponseEntity.status(401).body(Map.of("success", false, "error", "Invalid Git Token"));
        }
    }

    // 2. Fetch Open PRs
    @PostMapping(path = "/pull-requests")
    public ResponseEntity<Map<String, Object>> getPullRequests(@RequestBody Map<String, String> request) {
        try {
            String provider = request.getOrDefault("provider", "github").trim().toLowerCase();
            String token = request.get("gitToken");
            String rawRepoPath = request.get("repoPath");

            String repoPath = sanitizeRepoPath(rawRepoPath);
            if (!repoPath.contains("/")) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "error", "Please provide owner/repository format (e.g. 'workspace/repo')"
                ));
            }

            if ("bitbucket".equals(provider)) {
                return fetchBitbucketPullRequests(repoPath, token, request.get("gitUsername"), request.get("bitbucketTokenType"), request.get("hostUrl"));
            }
            if ("gitlab".equals(provider)) {
                return fetchGitlabMergeRequests(repoPath, token, request.get("hostUrl"));
            }

            String[] parts = repoPath.split("/");
            String owner = parts[0];
            String repo = parts[1];

            String authHeader = (token != null && token.startsWith("github_pat_"))
                    ? "Bearer " + token
                    : "token " + token;

            RestClient restClient = RestClient.create();

            List<Map<String, Object>> rawPrs = restClient.get()
                    .uri("https://api.github.com/repos/{owner}/{repo}/pulls?state=open", owner, repo)
                    .header("Authorization", authHeader)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});

            List<Map<String, Object>> prList = new ArrayList<>();
            if (rawPrs != null) {
                for (Map<String, Object> pr : rawPrs) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> user = (Map<String, Object>) pr.get("user");
                    @SuppressWarnings("unchecked")
                    Map<String, Object> head = (Map<String, Object>) pr.get("head");
                    @SuppressWarnings("unchecked")
                    Map<String, Object> base = (Map<String, Object>) pr.get("base");
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("number", pr.get("number"));
                    item.put("title", pr.get("title"));
                    item.put("author", user != null ? user.get("login") : "unknown");
                    item.put("head", head != null ? head.get("ref") : "source");
                    item.put("base", base != null ? base.get("ref") : "main");
                    item.put("status", pr.getOrDefault("state", "open"));
                    prList.add(item);
                }
            }

            return ResponseEntity.ok(Map.of("success", true, "pullRequests", prList));

        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    private ResponseEntity<Map<String, Object>> fetchBitbucketPullRequests(
            String repoPath,
            String token,
            String username,
            String tokenType,
            String hostUrl) {
        String authHeader = buildBitbucketAuthHeader(token, username, tokenType);
        String[] parts = repoPath.split("/");
        if (parts.length < 2) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "Invalid Bitbucket workspace/repo path"));
        }
        String workspace = parts[0];
        String repo = parts[1];
        String baseHost = (hostUrl != null && !hostUrl.isBlank()) ? hostUrl.trim().replaceAll("/+$", "") : "https://bitbucket.org";

        if (!baseHost.toLowerCase().contains("bitbucket.org")) {
            Map<String, Object> response = RestClient.create().get()
                    .uri("{host}/rest/api/1.0/projects/{project}/repos/{repo}/pull-requests?state=OPEN&limit=30", baseHost, workspace, repo)
                    .header("Authorization", authHeader)
                    .header("Accept", "application/json")
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
            List<Map<String, Object>> prList = new ArrayList<>();
            if (response != null && response.get("values") instanceof List<?> values) {
                for (Object raw : values) {
                    if (raw instanceof Map<?, ?> pr) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("number", pr.get("id"));
                        item.put("title", pr.get("title"));
                        item.put("author", "Bitbucket User");
                        item.put("status", String.valueOf(pr.get("state")).toLowerCase());
                        prList.add(item);
                    }
                }
            }
            return ResponseEntity.ok(Map.of("success", true, "pullRequests", prList));
        }

        Map<String, Object> response = RestClient.create().get()
                .uri("https://api.bitbucket.org/2.0/repositories/{workspace}/{repo}/pullrequests?state=OPEN&pagelen=30", workspace, repo)
                .header("Authorization", authHeader)
                .header("Accept", "application/json")
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});

        List<Map<String, Object>> prList = new ArrayList<>();
        if (response != null && response.get("values") instanceof List<?> values) {
            for (Object raw : values) {
                if (raw instanceof Map<?, ?> pr) {
                    Map<?, ?> author = pr.get("author") instanceof Map<?, ?> m ? m : null;
                    Map<?, ?> source = pr.get("source") instanceof Map<?, ?> m ? m : null;
                    Map<?, ?> destination = pr.get("destination") instanceof Map<?, ?> m ? m : null;
                    Map<?, ?> srcBranch = source != null && source.get("branch") instanceof Map<?, ?> m ? m : null;
                    Map<?, ?> dstBranch = destination != null && destination.get("branch") instanceof Map<?, ?> m ? m : null;

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("number", pr.get("id"));
                    item.put("title", pr.get("title"));
                    item.put("author", author != null
                            ? (author.get("display_name") != null ? author.get("display_name") : author.get("nickname"))
                            : "Unknown");
                    item.put("head", srcBranch != null ? srcBranch.get("name") : "source");
                    item.put("base", dstBranch != null ? dstBranch.get("name") : "main");
                    item.put("status", pr.get("state") != null ? String.valueOf(pr.get("state")).toLowerCase() : "open");
                    item.put("description", pr.get("description") != null ? pr.get("description") : "");
                    item.put("createdAt", pr.get("created_on") != null ? pr.get("created_on") : "");
                    prList.add(item);
                }
            }
        }
        return ResponseEntity.ok(Map.of("success", true, "pullRequests", prList));
    }

    private ResponseEntity<Map<String, Object>> fetchGitlabMergeRequests(String repoPath, String token, String hostUrl) {
        String baseHost = (hostUrl != null && !hostUrl.isBlank()) ? hostUrl.trim().replaceAll("/+$", "") : "https://gitlab.com";
        List<Map<String, Object>> rawMrs = RestClient.create().get()
                .uri(baseHost + "/api/v4/projects/{project}/merge_requests?state=opened&per_page=30", repoPath)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
        List<Map<String, Object>> prList = new ArrayList<>();
        if (rawMrs != null) {
            for (Map<String, Object> mr : rawMrs) {
                Map<?, ?> author = mr.get("author") instanceof Map<?, ?> m ? m : null;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("number", mr.get("iid"));
                item.put("title", mr.get("title"));
                item.put("author", author != null ? author.get("username") : "Unknown");
                item.put("head", mr.get("source_branch"));
                item.put("base", mr.get("target_branch"));
                item.put("status", "open");
                prList.add(item);
            }
        }
        return ResponseEntity.ok(Map.of("success", true, "pullRequests", prList));
    }

    private static String buildBitbucketAuthHeader(String token, String username, String tokenType) {
        String cleanToken = token != null ? token.trim() : "";
        if ("basic".equalsIgnoreCase(tokenType) && username != null && !username.isBlank()) {
            String raw = username.trim() + ":" + cleanToken;
            return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        }
        return "Bearer " + cleanToken;
    }

    private String sanitizeRepoPath(String input) {
        if (input == null || input.isBlank()) return "";
        String path = input.trim();
        path = path.replaceFirst("^https?://(?:[^@/]+@)?(?:github\\.com|bitbucket\\.org|gitlab\\.com)/", "");
        path = path.replaceFirst("\\.git$", "");
        if (path.contains("/tree/")) path = path.substring(0, path.indexOf("/tree/"));
        if (path.contains("/blob/")) path = path.substring(0, path.indexOf("/blob/"));
        return path.replaceAll("^/+|/+$", "");
    }

    @PreAuthorize(RoleConstants.HAS_INTEGRATION_ACCESS)
    @PostMapping("/create-branch")
    public ResponseEntity<Map<String, Object>> createBranch(@RequestBody CreateBranchRequest request) {
        try {
            // Branch creation service logic
            Map<String, Object> result = gitBranchService.createBranch(request);
            return ResponseEntity.ok(result);
        } catch (org.springframework.web.client.HttpClientErrorException.Forbidden e) {
            // Print exact error returned by GitHub API to stdout/logs
            System.err.println("GitHub API Error Details: " + e.getResponseBodyAsString());
            throw e;
        }
    }

    @PostMapping("/repositories")
    public ResponseEntity<List<?>> getRepositories(@RequestBody FetchRepositoriesRequest request) {
        List<?> repositories = gitRepositoryService.fetchRepositories(request);
        return ResponseEntity.ok(repositories);
    }


    @PostMapping("/repository/tree")
    public ResponseEntity<Object> getRepositoryTree(@RequestBody FetchTreeRequest request) {
        Object treeData = gitTreeService.fetchRepositoryTree(request);
        return ResponseEntity.ok(treeData);
    }


    @PostMapping("/repository/file")
    public ResponseEntity<Map<String, Object>> readFile(@RequestBody FileRequest request) {
        Map<String, Object> fileData = gitFileService.readFile(request);
        return ResponseEntity.ok(fileData);
    }

    @PreAuthorize(RoleConstants.HAS_INTEGRATION_ACCESS)
    @PutMapping("/repository/file/commit")
    public ResponseEntity<Map<String, Object>> commitFile(@RequestBody FileRequest request) {
        Map<String, Object> commitResult = gitFileService.commitFile(request);
        return ResponseEntity.ok(commitResult);
    }

    @PreAuthorize(RoleConstants.HAS_INTEGRATION_ACCESS)
    @PostMapping("/repository/commit-push")
    public ResponseEntity<Map<String, Object>> commitAndPush(@RequestBody FileRequest request) {
        Map<String, Object> result = gitFileService.commitAndPushFile(request);
        return ResponseEntity.ok(result);
    }

}