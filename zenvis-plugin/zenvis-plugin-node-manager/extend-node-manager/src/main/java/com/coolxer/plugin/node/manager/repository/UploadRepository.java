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

    private final NamedParameterJdbcTemplate jdbc;

    public UploadRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long create(String fileName, long size, String mode, boolean overwrite, int chunkSize,
                       String createBy) {
        String uid = UUID.randomUUID().toString();
        String prefix = "uploads/" + uid + "/";
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_upload (upload_uid, file_name, size, mode, overwrite, chunk_size, "
                            + "status, object_prefix, create_by, create_time) VALUES (:uid, :fileName, :size, "
                            + ":mode, :overwrite, :chunkSize, 'UPLOADING', :prefix, :createBy, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", uid)
                            .addValue("fileName", fileName)
                            .addValue("size", size)
                            .addValue("mode", mode)
                            .addValue("overwrite", overwrite)
                            .addValue("chunkSize", chunkSize)
                            .addValue("prefix", prefix)
                            .addValue("createBy", createBy),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public UploadRecord find(long id) {
        try {
            List<UploadRecord> rows = jdbc.query("SELECT id, upload_uid, file_name, size, mode, overwrite, "
                            + "chunk_size, status, object_prefix, create_by, create_time, complete_time "
                            + "FROM t_nm_upload WHERE id = :id",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> new UploadRecord(
                            rs.getLong("id"),
                            rs.getString("upload_uid"),
                            rs.getString("file_name"),
                            rs.getLong("size"),
                            rs.getString("mode"),
                            rs.getBoolean("overwrite"),
                            rs.getInt("chunk_size"),
                            rs.getString("status"),
                            rs.getString("object_prefix"),
                            rs.getString("create_by"),
                            TimeSupport.iso(rs, "create_time"),
                            TimeSupport.iso(rs, "complete_time")));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public List<UploadPart> parts(long uploadId) {
        try {
            return jdbc.query("SELECT id, part_no, chunk_offset, size, sha256, object_key, create_time "
                            + "FROM t_nm_upload_part WHERE upload_id = :id ORDER BY part_no",
                    new MapSqlParameterSource("id", uploadId),
                    (rs, rowNum) -> new UploadPart(
                            rs.getLong("id"),
                            rs.getInt("part_no"),
                            rs.getLong("chunk_offset"),
                            rs.getLong("size"),
                            rs.getString("sha256"),
                            rs.getString("object_key"),
                            TimeSupport.iso(rs, "create_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public long uploadedBytes(long uploadId) {
        Long value = jdbc.queryForObject("SELECT COALESCE(SUM(size),0) FROM t_nm_upload_part "
                + "WHERE upload_id = :id", new MapSqlParameterSource("id", uploadId), Long.class);
        return value == null ? 0 : value;
    }

    public void addPart(long uploadId, int partNo, long offset, long size, String sha256, String objectKey) {
        try {
            jdbc.update("INSERT INTO t_nm_upload_part (upload_id, part_no, chunk_offset, size, sha256, object_key, "
                            + "create_time) VALUES (:uploadId, :partNo, :offset, :size, :sha256, :objectKey, "
                            + "UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uploadId", uploadId)
                            .addValue("partNo", partNo)
                            .addValue("offset", offset)
                            .addValue("size", size)
                            .addValue("sha256", sha256)
                            .addValue("objectKey", objectKey));
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("该分块已上传");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public void complete(long uploadId) {
        try {
            jdbc.update("UPDATE t_nm_upload SET status = 'COMPLETE', complete_time = UTC_TIMESTAMP(3) "
                    + "WHERE id = :id", new MapSqlParameterSource("id", uploadId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public UploadView view(UploadRecord upload) {
        List<UploadPart> parts = parts(upload.id());
        long uploaded = parts.stream().mapToLong(UploadPart::size).sum();
        List<UploadPartView> partViews = parts.stream()
                .map(part -> new UploadPartView(part.partNo(), part.offset(), part.size(), part.sha256(),
                        part.createTime()))
                .toList();
        return new UploadView(upload.id(), upload.uploadUid(), upload.fileName(), upload.size(), upload.mode(),
                upload.overwrite(), upload.chunkSize(), parts.size(), uploaded, upload.status(),
                upload.createBy(), upload.createTime(), upload.completeTime(), partViews);
    }

    public List<UploadRecord> stale(Instant cutoff) {
        try {
            return jdbc.query("SELECT id, upload_uid, file_name, size, mode, overwrite, chunk_size, status, "
                            + "object_prefix, create_by, create_time, complete_time FROM t_nm_upload "
                            + "WHERE create_time < :cutoff",
                    new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)),
                    (rs, rowNum) -> new UploadRecord(
                            rs.getLong("id"),
                            rs.getString("upload_uid"),
                            rs.getString("file_name"),
                            rs.getLong("size"),
                            rs.getString("mode"),
                            rs.getBoolean("overwrite"),
                            rs.getInt("chunk_size"),
                            rs.getString("status"),
                            rs.getString("object_prefix"),
                            rs.getString("create_by"),
                            TimeSupport.iso(rs, "create_time"),
                            TimeSupport.iso(rs, "complete_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public void delete(long uploadId) {
        try {
            jdbc.update("DELETE FROM t_nm_upload_part WHERE upload_id = :id",
                    new MapSqlParameterSource("id", uploadId));
            jdbc.update("DELETE FROM t_nm_upload WHERE id = :id", new MapSqlParameterSource("id", uploadId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("上传数据库当前不可用");
        }
    }

    public record UploadRecord(long id, String uploadUid, String fileName, long size, String mode,
                               boolean overwrite, int chunkSize, String status, String objectPrefix,
                               String createBy, String createTime, String completeTime) {
    }

    public record UploadPart(long id, int partNo, long offset, long size, String sha256,
                             String objectKey, String createTime) {
    }
}
