package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.EngineModels.ScheduleRecord;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ScheduleRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ScheduleRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ScheduleRecord find() {
        try {
            List<ScheduleRecord> rows = jdbc.query(
                    "SELECT enabled, cron_expression, start_offset_days, start_offset_hours, "
                            + "end_offset_days, end_offset_hours, updated_by, create_time, update_time "
                            + "FROM t_denoise_schedule WHERE id = 1",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> {
                        ScheduleRecord record = new ScheduleRecord();
                        record.enabled = rs.getBoolean("enabled");
                        record.cronExpression = rs.getString("cron_expression");
                        record.startOffsetDays = rs.getInt("start_offset_days");
                        record.startOffsetHours = rs.getInt("start_offset_hours");
                        record.endOffsetDays = rs.getInt("end_offset_days");
                        record.endOffsetHours = rs.getInt("end_offset_hours");
                        record.updatedBy = rs.getString("updated_by");
                        record.createTime = TimeSupport.rfc3339FromMysql(rs.getString("create_time"));
                        record.updateTime = TimeSupport.rfc3339FromMysql(rs.getString("update_time"));
                        return record;
                    });
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("定时任务数据库当前不可用");
        }
    }

    public void update(ScheduleRecord record, String operatorId) {
        try {
            int updated = jdbc.update(
                    "UPDATE t_denoise_schedule SET enabled = :enabled, cron_expression = :cron, "
                            + "start_offset_days = :startDays, start_offset_hours = :startHours, "
                            + "end_offset_days = :endDays, end_offset_hours = :endHours, "
                            + "updated_by = :operatorId, update_time = UTC_TIMESTAMP(3) WHERE id = 1",
                    new MapSqlParameterSource()
                            .addValue("enabled", record.enabled)
                            .addValue("cron", record.cronExpression)
                            .addValue("startDays", record.startOffsetDays)
                            .addValue("startHours", record.startOffsetHours)
                            .addValue("endDays", record.endOffsetDays)
                            .addValue("endHours", record.endOffsetHours)
                            .addValue("operatorId", operatorId));
            if (updated == 0) {
                throw ApiException.unavailable("定时任务配置不存在，请先执行插件数据库迁移");
            }
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("定时任务数据库当前不可用");
        }
    }
}
