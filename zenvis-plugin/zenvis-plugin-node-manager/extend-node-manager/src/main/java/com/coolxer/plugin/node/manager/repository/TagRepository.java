package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.TagUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.TagView;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

@Component
public class TagRepository {

    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final NamedParameterJdbcTemplate jdbc;

    public TagRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<TagView> list() {
        try {
            return jdbc.query("SELECT id, name, color, description FROM t_nm_tag ORDER BY name",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new TagView(rs.getLong("id"), rs.getString("name"),
                            rs.getString("color"), rs.getString("description")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("标签数据库当前不可用");
        }
    }

    public long create(TagUpsert request) {
        String color = validateColor(request.color());
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_tag (name, color, description, create_time, update_time) "
                            + "VALUES (:name, :color, :description, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("name", trim(request.name()))
                            .addValue("color", color)
                            .addValue("description", trim(request.description())),
                    holder, new String[]{"id"});
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("标签名称已存在");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("标签数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public void update(long id, TagUpsert request) {
        String color = validateColor(request.color());
        try {
            int changed = jdbc.update("UPDATE t_nm_tag SET name = :name, color = :color, "
                            + "description = :description, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("name", trim(request.name()))
                            .addValue("color", color)
                            .addValue("description", trim(request.description())));
            if (changed == 0) {
                throw ApiException.notFound("标签不存在");
            }
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("标签名称已存在");
        } catch (ApiException exception) {
            throw exception;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("标签数据库当前不可用");
        }
    }

    public void delete(long id) {
        try {
            jdbc.update("DELETE FROM t_nm_node_tag WHERE tag_id = :id", new MapSqlParameterSource("id", id));
            int changed = jdbc.update("DELETE FROM t_nm_tag WHERE id = :id", new MapSqlParameterSource("id", id));
            if (changed == 0) {
                throw ApiException.notFound("标签不存在");
            }
        } catch (ApiException exception) {
            throw exception;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("标签数据库当前不可用");
        }
    }

    public long total() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_tag",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    private String validateColor(String value) {
        String color = value == null || value.isBlank() ? "#4B7BEC" : value.trim();
        if (!COLOR.matcher(color).matches()) {
            throw ApiException.badRequest("颜色必须是 #RRGGBB");
        }
        return color.toUpperCase();
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
