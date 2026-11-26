package com.turtlepick.agent.core.http;

public final class CompletedTraceFile {

    private final String serverId;
    private final String commitHash;
    private final String fileName;
    /** 파일을 쓰면서 계산한 SHA-256 소문자 hex. 엔진이 저장 전에 파일 내용과 대조한다. */
    private final String sha256;

    public CompletedTraceFile(String serverId, String commitHash, String fileName, String sha256) {
        this.serverId = serverId;
        this.commitHash = commitHash;
        this.fileName = fileName;
        this.sha256 = sha256;
    }

    public String getServerId() {
        return serverId;
    }

    public String getCommitHash() {
        return commitHash;
    }

    public String getFileName() {
        return fileName;
    }

    public String getSha256() {
        return sha256;
    }
}
