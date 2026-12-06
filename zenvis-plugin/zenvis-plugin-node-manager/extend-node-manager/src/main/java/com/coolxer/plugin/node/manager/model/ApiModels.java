package com.coolxer.plugin.node.manager.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;
import java.util.Map;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public final class ApiModels {

    private ApiModels() {
    }

    public record TagView(long id, String name, String color, String description) {
    }

    public record GroupView(long id, long parentId, String name, String description, int sortOrder,
                            long nodeCount, List<GroupView> children) {
    }

    public record NodeView(long id, String nodeUid, String agentId, String name, String nodeType,
                           String agentUrl, Long groupId, String groupName, String status, boolean enabled,
                           boolean tlsSkipVerify, String lastSuccessTime, String lastError, String os,
                           String arch, String agentVersion, String hostname, String platform,
                           long uptimeSeconds, Double cpuPercent, Double memoryPercent, Double diskPercent,
                           List<TagView> tags, String createBy, String createTime, String updateTime,
                           String signingKeyId, boolean signingConfigured) {
    }

    public record NodeKeyView(String keyId, String publicKey, String protocolVersion, boolean configured) {
    }

    public record NodeUpsert(Long id, String name, String agentId, String agentUrl, String nodeType,
                             Long groupId, Boolean enabled, Boolean tlsSkipVerify, List<Long> tagIds) {
    }

    public record BulkRequest(List<Long> ids, String action, Long groupId) {
    }

    public record GroupUpsert(Long id, Long parentId, String name, String description, Integer sortOrder) {
    }

    public record GroupDeleteRequest(long id, Long moveToGroupId) {
    }

    public record TagUpsert(Long id, String name, String color, String description) {
    }

    public record IdRequest(long id) {
    }

    public record TaskTargetView(long id, long nodeId, String nodeUid, String nodeName, String status,
                                 String agentJobId, String errorSummary, String result, String startedAt,
                                 String finishedAt) {
    }

    public record TaskView(long id, String taskUid, String name, String taskType, String status,
                           Map<String, Object> payload, int totalTargets, int successTargets, int failedTargets,
                           String createBy, Long retryOfTaskId, String cronExpr, boolean scheduleEnabled,
                           String nextRunTime, String lastRunTime, String lastRunStatus,
                           Long scheduleRunOfTaskId, String createTime, String startTime,
                           String finishTime, List<TaskTargetView> targets) {
    }

    public record TaskCreateRequest(String name, String taskType, String targetType, List<Long> targetIds,
                                    String command, String scriptContent, String interpreter, List<String> args,
                                    String cwd, Map<String, String> env, Integer timeoutSeconds,
                                    Long fileUploadId, String targetPath, String fileMode, Boolean overwrite,
                                    String cronExpr, Boolean scheduleEnabled) {
    }

    public record UploadPartView(int partNo, long offset, long size, String sha256, String createTime) {
    }

    public record UploadView(long id, String uploadUid, String fileName, long size, String mode,
                             boolean overwrite, int chunkSize, int partCount, long uploadedBytes, String status,
                             String createBy, String createTime, String completeTime, List<UploadPartView> parts) {
    }

    public record UploadInitRequest(String fileName, Long size, String mode, Boolean overwrite) {
    }

    public record ConsoleFileRunRequest(List<Long> nodeIds, Long fileUploadId, String targetPath,
                                        String fileMode, Boolean overwrite) {
    }

    public record ShellSessionView(String sessionId, long nodeId, String status, int cols, int rows,
                                   String createTime, String lastActiveTime) {
    }

    public record ShellCreateRequest(Long nodeId, Integer cols, Integer rows) {
    }

    public record ShellInputRequest(String dataBase64) {
    }

    public record ShellResizeRequest(Integer cols, Integer rows) {
    }

    public record ShellOutputView(long cursor, String dataBase64, boolean eof, boolean gap) {
    }

    public record SettingsView(int pollIntervalSeconds, int offlineThreshold, int pollConcurrency,
                               int taskConcurrency, long maxFileBytes, int chunkBytes,
                               String bucket, int metricRetentionDays, int taskRetentionDays,
                               int stagingRetentionDays) {
    }

    public record SettingsSaveRequest(Integer pollIntervalSeconds, Integer offlineThreshold,
                                      Integer pollConcurrency, Integer taskConcurrency, Long maxFileBytes,
                                      Integer chunkBytes) {
    }

    public record OverviewView(long totalNodes, long onlineNodes, long offlineNodes, long unknownNodes,
                               long disabledNodes, long totalGroups, long totalTags, long runningTasks,
                               long failedTasks, List<NodeView> recentNodes) {
    }

    public record MetricPoint(String collectTime, Double cpuPercent, Long memoryUsedBytes,
                              Long memoryTotalBytes, Double memoryPercent, Long diskUsedBytes,
                              Long diskTotalBytes, Double diskPercent, Double load1, Double load5,
                              Double load15, Long netRxRate, Long netTxRate, Long processCount,
                              Long uptimeSeconds, String agentVersion) {
    }

    public record AgentManifest(String version, String protocolVersion, List<AgentBinary> binaries,
                                String checksumsUrl, String configTemplate) {
    }

    public record AgentBinary(String os, String arch, String fileName, String url, String installCommand) {
    }
}
