package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadPartView;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadView;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class UploadRepository {

    private static final String FILE_COLUMNS = "id, file_uid, file_name, size, mode, overwrite, chunk_size, "
            + "status, object_prefix, owner_task_uid, create_by, create_time, complete_time";

    private final NamedParameterJdbcTemplate jdbc;

    public UploadRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long create(String fileName, String mode, boolean overwrite, int chunkSize, String createBy) {
        String uid = UUID.randomUUID().toString();
        String prefix = "task-files/" + uid + "/";
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_file (file_uid, file_name, size, mode, overwrite, chunk_size, "
                            + "status, object_prefix, create_by, create_time) VALUES (:uid, :fileName, 0, "
                            + ":mode, :overwrite, :chunkSize, 'UPLOADING', :prefix, :createBy, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", uid)
                            .addValue("fileName", fileName)
                            .addValue("mode", mode)
                            .addValue("overwrite", overwrite)
                            .addValue("chunkSize", chunkSize)
                            .addValue("prefix", prefix)
                            .addValue("createBy", createBy),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public UploadRecord find(long id) {
        try {
            List<UploadRecord> rows = jdbc.query("SELECT " + FILE_COLUMNS + " FROM t_nm_file WHERE id = :id",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> map(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public UploadRecord findByOwner(String ownerTaskUid) {
        try {
            List<UploadRecord> rows = jdbc.query("SELECT " + FILE_COLUMNS + " FROM t_nm_file "
                            + "WHERE owner_task_uid = :owner ORDER BY id DESC LIMIT 1",
                    new MapSqlParameterSource("owner", ownerTaskUid),
                    (rs, rowNum) -> map(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public List<UploadPart> parts(long fileId) {
        try {
            return jdbc.query("SELECT id, part_no, chunk_offset, size, sha256, object_key, create_time "
                            + "FROM t_nm_file_part WHERE file_id = :id ORDER BY part_no",
                    new MapSqlParameterSource("id", fileId),
                    (rs, rowNum) -> new UploadPart(
                            rs.getLong("id"),
                            rs.getInt("part_no"),
                            rs.getLong("chunk_offset"),
                            rs.getLong("size"),
                            rs.getString("sha256"),
                            rs.getString("object_key"),
                            TimeSupport.iso(rs, "create_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public UploadPart part(long fileId, int partNo) {
        try {
            List<UploadPart> rows = jdbc.query("SELECT id, part_no, chunk_offset, size, sha256, object_key, "
                            + "create_time FROM t_nm_file_part WHERE file_id = :id AND part_no = :partNo",
                    new MapSqlParameterSource().addValue("id", fileId).addValue("partNo", partNo),
                    (rs, rowNum) -> new UploadPart(
                            rs.getLong("id"),
                            rs.getInt("part_no"),
                            rs.getLong("chunk_offset"),
                            rs.getLong("size"),
                            rs.getString("sha256"),
                            rs.getString("object_key"),
                            TimeSupport.iso(rs, "create_time")));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public long uploadedBytes(long fileId) {
        Long value = jdbc.queryForObject("SELECT COALESCE(SUM(size),0) FROM t_nm_file_part "
                + "WHERE file_id = :id", new MapSqlParameterSource("id", fileId), Long.class);
        return value == null ? 0 : value;
    }

    public void addPart(long fileId, int partNo, long offset, long size, String sha256, String objectKey) {
        try {
            jdbc.update("INSERT INTO t_nm_file_part (file_id, part_no, chunk_offset, size, sha256, object_key, "
                            + "create_time) VALUES (:fileId, :partNo, :offset, :size, :sha256, :objectKey, "
                            + "UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("fileId", fileId)
                            .addValue("partNo", partNo)
                            .addValue("offset", offset)
                            .addValue("size", size)
                            .addValue("sha256", sha256)
                            .addValue("objectKey", objectKey));
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("该文件分块已上传");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public void complete(long fileId, long size) {
        try {
            jdbc.update("UPDATE t_nm_file SET status = 'READY', size = :size, complete_time = UTC_TIMESTAMP(3) "
                    + "WHERE id = :id", new MapSqlParameterSource().addValue("id", fileId).addValue("size", size));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public void attach(long fileId, String ownerTaskUid) {
        try {
            jdbc.update("UPDATE t_nm_file SET owner_task_uid = :owner WHERE id = :id "
                            + "AND (owner_task_uid IS NULL OR owner_task_uid = :owner)",
                    new MapSqlParameterSource().addValue("id", fileId).addValue("owner", ownerTaskUid));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public UploadView view(UploadRecord file) {
        List<UploadPart> parts = parts(file.id());
        long uploaded = parts.stream().mapToLong(UploadPart::size).sum();
        List<UploadPartView> partViews = parts.stream()
                .map(part -> new UploadPartView(part.partNo(), part.offset(), part.size(), part.sha256(),
                        part.createTime()))
                .toList();
        return new UploadView(file.id(), file.fileUid(), file.fileName(), file.size(), file.mode(),
                file.overwrite(), file.chunkSize(), parts.size(), uploaded, file.status(),
                file.ownerTaskUid(), file.createBy(), file.createTime(), file.completeTime(), partViews);
    }

    public List<UploadRecord> staleUnattached(Instant cutoff) {
        try {
            return jdbc.query("SELECT " + FILE_COLUMNS + " FROM t_nm_file "
                            + "WHERE owner_task_uid IS NULL AND create_time < :cutoff",
                    new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)),
                    (rs, rowNum) -> map(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    public void delete(long fileId) {
        try {
            jdbc.update("DELETE FROM t_nm_file_part WHERE file_id = :id",
                    new MapSqlParameterSource("id", fileId));
            jdbc.update("DELETE FROM t_nm_file WHERE id = :id", new MapSqlParameterSource("id", fileId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务文件数据库当前不可用");
        }
    }

    private UploadRecord map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new UploadRecord(
                rs.getLong("id"),
                rs.getString("file_uid"),
                rs.getString("file_name"),
                rs.getLong("size"),
                rs.getString("mode"),
                rs.getBoolean("overwrite"),
                rs.getInt("chunk_size"),
                rs.getString("status"),
                rs.getString("object_prefix"),
                rs.getString("owner_task_uid"),
                rs.getString("create_by"),
                TimeSupport.iso(rs, "create_time"),
                TimeSupport.iso(rs, "complete_time"));
    }

    public record UploadRecord(long id, String fileUid, String fileName, long size, String mode,
                               boolean overwrite, int chunkSize, String status, String objectPrefix,
                               String ownerTaskUid, String createBy, String createTime,
                               String completeTime) {
    }

    public record UploadPart(long id, int partNo, long offset, long size, String sha256,
                             String objectKey, String createTime) {
    }
}
