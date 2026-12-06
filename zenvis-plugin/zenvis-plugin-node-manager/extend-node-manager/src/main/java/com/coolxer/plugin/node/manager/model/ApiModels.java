package com.coolxer.plugin.node.manager.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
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

    public record GroupView(long id, String name, String description, long nodeCount) {
    }

    public record NodeView(long id, String nodeUid, String agentId, String name, String nodeType,
                           String agentUrl, Long groupId, String groupName, String status, boolean enabled,
                           boolean tlsSkipVerify, String lastSuccessTime, String lastError, String os,
                           String arch, String agentVersion, String hostname, String platform,
                           String ipAddress, List<String> ipAddresses, int cpuCores,
                           long uptimeSeconds, Double cpuPercent,
                           long memoryTotalBytes, long memoryUsedBytes, Double memoryPercent,
                           long diskTotalBytes, long diskUsedBytes, Double diskPercent,
                           List<TagView> tags, String createBy, String createTime, String updateTime,
                           String signingKeyId, boolean signingConfigured) {
    }

    public record NodeKeyView(String keyId, String publicKey, String protocolVersion, boolean configured) {
    }

    public record NodeUpsert(Long id, String name, String agentId, String agentUrl, String nodeType,
                             Long groupId, Boolean enabled, Boolean tlsSkipVerify, List<Long> tagIds) {
    }

    public record GroupUpsert(String name, String description) {
    }

    public record TagUpsert(Long id, String name, String color, String description) {
    }

    public record IdRequest(long id) {
    }

    public record TaskTargetView(long id, long nodeId, String nodeUid, String nodeName, String status,
                                 String agentJobId, String errorSummary, Map<String, Object> result,
                                 String startedAt, String finishedAt, int progressPercent,
                                 Long durationMs) {
    }

    public record TaskView(long id, String taskUid, String name, String taskType, String status,
                           String recordType, String scheduleMode, String scheduledTime,
                           String triggerType, Map<String, Object> payload, int totalTargets,
                           int successTargets, int failedTargets, String createBy, Long retryOfTaskId,
                           String cronExpr, boolean scheduleEnabled, String nextRunTime,
                           String lastRunTime, String lastRunStatus, Long scheduleRunOfTaskId,
                           Long definitionId, Long fileId, TaskFileView file, String createTime,
                           String startTime, String finishTime, Long durationMs,
                           List<TaskTargetView> targets, List<TaskEventView> events) {
    }

    public record TaskCreateRequest(String name, String taskType, String targetType, List<Long> targetIds,
                                    String command, String scriptContent, String interpreter, List<String> args,
                                    String cwd, Map<String, String> env, Integer timeoutSeconds,
                                    Long fileId, String targetPath, String fileMode, Boolean overwrite,
                                    String cronExpr, Boolean scheduleEnabled, String scheduleMode,
                                    String scheduledTime, List<Long> nodeIds, Long groupId,
                                    List<Long> tagIds) {
    }

    public record TaskFileView(long id, String fileUid, String fileName, long size, String status,
                               String createTime) {
    }

    public record TaskEventView(long id, Long targetId, String nodeName, String eventType,
                                String message, Map<String, Object> detail, String createTime) {
    }

    public record UploadPartView(int partNo, long offset, long size, String sha256, String createTime) {
    }

    public record UploadView(long id, String uploadUid, String fileName, long size, String mode,
                             boolean overwrite, int chunkSize, int partCount, long uploadedBytes, String status,
                             String ownerTaskUid, String createBy, String createTime, String completeTime,
                             List<UploadPartView> parts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FileStartRequest(String filename) {
    }

    public record FileStartView(@JsonProperty("uploadId") String uploadId, String key,
                                @JsonProperty("chunkSize") int chunkSize) {
    }

    public record FileCompletePart(@JsonProperty("partNumber") int partNumber, String eTag) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FileCompleteRequest(String filename, String key,
                                      @JsonProperty("uploadId") Long uploadId,
                                      @JsonProperty("partList") List<FileCompletePart> partList) {
    }

    public record ConsoleFileRunRequest(List<Long> nodeIds, Long fileId, String targetPath,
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
                               String bucket, String publicBaseUrl, int metricRetentionDays) {
    }

    public record SettingsSaveRequest(Integer pollIntervalSeconds, Integer offlineThreshold,
                                      Integer pollConcurrency, Integer taskConcurrency, Long maxFileBytes,
                                      Integer chunkBytes, String publicBaseUrl) {
    }

    public record OverviewView(long totalNodes, long onlineNodes, long offlineNodes, long unknownNodes,
                               long disabledNodes, long totalGroups, long totalTags, long runningTasks,
                               long failedTasks, ClusterSummary cluster, List<NodeView> recentNodes) {
    }

    public record ClusterSummary(long onlineNodes, long totalCores, Double avgCpuPercent,
                                 long memoryTotalBytes, long memoryUsedBytes, Double memoryPercent,
                                 long diskTotalBytes, long diskUsedBytes, Double diskPercent,
                                 String lastSampleTime) {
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

    public record NodeDeployCommand(String os, String arch, String label, String fileName,
                                    String downloadUrl, String installCommand, boolean suggested) {
    }

    public record NodeDeployView(String agentId, String keyId, String publicKey,
                                 String allowedSourceCidrs, boolean ready, String warning,
                                 String securityNote, List<NodeDeployCommand> commands) {
    }
}
