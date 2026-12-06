package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupView;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GroupRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GroupRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<GroupView> flat() {
        try {
            return jdbc.query("SELECT g.id, g.name, g.description, "
                            + "(SELECT COUNT(*) FROM t_nm_node n WHERE n.group_id = g.id) AS node_count "
                            + "FROM t_nm_group g ORDER BY g.name, g.id",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new GroupView(rs.getLong("id"), rs.getString("name"),
                            rs.getString("description"), rs.getLong("node_count")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("组别数据库当前不可用");
        }
    }

    public GroupView find(long id) {
        return flat().stream().filter(group -> group.id() == id).findFirst().orElse(null);
    }

    public long create(GroupUpsert request) {
        String name = requireName(request == null ? null : request.name());
        ensureUniqueName(name);
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_group (name, description, create_time, update_time) "
                            + "VALUES (:name, :description, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("name", name)
                            .addValue("description", trim(request.description())),
                    holder, new String[]{"id"});
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("组别名称已存在");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("组别数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public long total() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_group",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    private String requireName(String value) {
        String name = trim(value);
        if (name == null || name.isBlank()) {
            throw ApiException.badRequest("组别名称不能为空");
        }
        return name;
    }

    private void ensureUniqueName(String name) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_group WHERE name = :name",
                new MapSqlParameterSource("name", name), Long.class);
        if (count != null && count > 0) {
            throw ApiException.conflict("组别名称已存在");
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
