package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupView;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GroupRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GroupRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<GroupView> flat() {
        try {
            return jdbc.query("SELECT g.id, g.parent_id, g.name, g.description, g.sort_order, "
                            + "(SELECT COUNT(*) FROM t_nm_node n WHERE n.group_id = g.id) AS node_count "
                            + "FROM t_nm_group g ORDER BY g.sort_order, g.id",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new GroupView(rs.getLong("id"), rs.getLong("parent_id"),
                            rs.getString("name"), rs.getString("description"), rs.getInt("sort_order"),
                            rs.getLong("node_count"), List.of()));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("分组数据库当前不可用");
        }
    }

    public List<GroupView> tree() {
        List<GroupView> flat = flat();
        Map<Long, List<GroupView>> children = new LinkedHashMap<>();
        for (GroupView group : flat) {
            children.computeIfAbsent(group.parentId(), key -> new ArrayList<>()).add(group);
        }
        return build(0, children);
    }

    private List<GroupView> build(long parentId, Map<Long, List<GroupView>> children) {
        List<GroupView> result = new ArrayList<>();
        for (GroupView group : children.getOrDefault(parentId, List.of())) {
            List<GroupView> nested = build(group.id(), children);
            long total = group.nodeCount();
            for (GroupView child : nested) {
                total += child.nodeCount();
            }
            result.add(new GroupView(group.id(), group.parentId(), group.name(), group.description(),
                    group.sortOrder(), total, nested));
        }
        return result;
    }

    public GroupView find(long id) {
        return flat().stream().filter(group -> group.id() == id).findFirst().orElse(null);
    }

    public long create(GroupUpsert request) {
        validateParent(request.parentId() == null ? 0 : request.parentId(), 0);
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_group (parent_id, name, description, sort_order, create_time, update_time) "
                            + "VALUES (:parentId, :name, :description, :sortOrder, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("parentId", request.parentId() == null ? 0 : request.parentId())
                            .addValue("name", trim(request.name()))
                            .addValue("description", trim(request.description()))
                            .addValue("sortOrder", request.sortOrder() == null ? 0 : request.sortOrder()),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("分组数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public void update(long id, GroupUpsert request) {
        if (find(id) == null) {
            throw ApiException.notFound("分组不存在");
        }
        long parentId = request.parentId() == null ? 0 : request.parentId();
        if (parentId == id || descendants(id).contains(parentId)) {
            throw ApiException.badRequest("不能把分组移动到自身或其子分组下");
        }
        validateParent(parentId, id);
        try {
            jdbc.update("UPDATE t_nm_group SET parent_id = :parentId, name = :name, description = :description, "
                            + "sort_order = :sortOrder, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("parentId", parentId)
                            .addValue("name", trim(request.name()))
                            .addValue("description", trim(request.description()))
                            .addValue("sortOrder", request.sortOrder() == null ? 0 : request.sortOrder()));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("分组数据库当前不可用");
        }
    }

    public void delete(long id, Long moveToGroupId) {
        if (find(id) == null) {
            throw ApiException.notFound("分组不存在");
        }
        List<Long> childGroups = jdbc.query("SELECT id FROM t_nm_group WHERE parent_id = :id",
                new MapSqlParameterSource("id", id), (rs, rowNum) -> rs.getLong(1));
        Long nodes = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_node WHERE group_id = :id",
                new MapSqlParameterSource("id", id), Long.class);
        boolean hasNodes = nodes != null && nodes > 0;
        if (!childGroups.isEmpty() || hasNodes) {
            if (moveToGroupId == null) {
                throw ApiException.badRequest("分组下仍有子分组或节点，请指定 move_to_group_id");
            }
            if (moveToGroupId == id || descendants(id).contains(moveToGroupId)) {
                throw ApiException.badRequest("不能迁移到自身或其子分组");
            }
            validateParent(moveToGroupId, 0);
            jdbc.update("UPDATE t_nm_node SET group_id = :target, update_time = UTC_TIMESTAMP(3) "
                            + "WHERE group_id = :id",
                    new MapSqlParameterSource().addValue("target", moveToGroupId).addValue("id", id));
            jdbc.update("UPDATE t_nm_group SET parent_id = :target, update_time = UTC_TIMESTAMP(3) "
                            + "WHERE parent_id = :id",
                    new MapSqlParameterSource().addValue("target", moveToGroupId).addValue("id", id));
        }
        try {
            jdbc.update("DELETE FROM t_nm_group WHERE id = :id", new MapSqlParameterSource("id", id));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("分组数据库当前不可用");
        }
    }

    public long total() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_group",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public List<Long> descendants(long id) {
        try {
            return jdbc.query("WITH RECURSIVE tree AS (SELECT id FROM t_nm_group WHERE parent_id = :id "
                            + "UNION ALL SELECT g.id FROM t_nm_group g JOIN tree t ON g.parent_id = t.id) "
                            + "SELECT id FROM tree",
                    new MapSqlParameterSource("id", id), (rs, rowNum) -> rs.getLong(1));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("分组数据库当前不可用");
        }
    }

    private void validateParent(long parentId, long selfId) {
        if (parentId == 0) {
            return;
        }
        if (parentId == selfId) {
            throw ApiException.badRequest("父分组不能是自身");
        }
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_group WHERE id = :id",
                new MapSqlParameterSource("id", parentId), Long.class);
        if (count == null || count == 0) {
            throw ApiException.badRequest("父分组不存在");
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
