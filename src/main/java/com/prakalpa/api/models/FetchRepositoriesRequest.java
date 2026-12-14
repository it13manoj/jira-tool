package com.prakalpa.api.models;

public class FetchRepositoriesRequest {
    private String gitToken;
    private String hostUrl;
    private String provider;
    private String userId;
    private String bitbucketTokenType;
    private String gitUsername;
    private String repoPath;

    // Getters and Setters
    public String getGitToken() { return gitToken; }
    public void setGitToken(String gitToken) { this.gitToken = gitToken; }

    public String getHostUrl() { return hostUrl; }
    public void setHostUrl(String hostUrl) { this.hostUrl = hostUrl; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getBitbucketTokenType() { return bitbucketTokenType; }
    public void setBitbucketTokenType(String bitbucketTokenType) { this.bitbucketTokenType = bitbucketTokenType; }

    public String getGitUsername() { return gitUsername; }
    public void setGitUsername(String gitUsername) { this.gitUsername = gitUsername; }

    public String getRepoPath() { return repoPath; }
    public void setRepoPath(String repoPath) { this.repoPath = repoPath; }
}
