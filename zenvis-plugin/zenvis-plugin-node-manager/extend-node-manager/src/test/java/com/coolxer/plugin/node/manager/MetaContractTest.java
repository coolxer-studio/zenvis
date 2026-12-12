package com.coolxer.plugin.node.manager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetaContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void packageMetadataMatchesDirectoryAndVersion() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode index = MAPPER.readTree(plugin.resolve("index.json").toFile());
        assertEquals("com.coolxer.plugin.node.manager", index.path("package_name").asText());
        assertEquals("1.0.0", index.path("version").asText());
        assertTrue(Files.size(plugin.resolve("icon.png")) <= 40 * 1024);
        byte[] png = Files.readAllBytes(plugin.resolve("icon.png"));
        assertEquals(256, ((png[16] & 0xff) << 24) | ((png[17] & 0xff) << 16)
                | ((png[18] & 0xff) << 8) | (png[19] & 0xff));
        assertEquals(256, ((png[20] & 0xff) << 24) | ((png[21] & 0xff) << 16)
                | ((png[22] & 0xff) << 8) | (png[23] & 0xff));
        for (String dir : new String[]{"00_doc", "01_meta", "02_push-task", "03_api", "04_ui", "05_dashboard",
                "06_menu", "07_mcp", "08_rag", "09_skill"}) {
            assertTrue(Files.exists(plugin.resolve(dir)), "missing " + dir);
        }
    }

    @Test
    void metaIdsTablesAndOperatorsAreConsistent() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode meta = MAPPER.readTree(plugin.resolve("01_meta/meta-node-manager.json").toFile());
        JsonNode entities = meta.path("entity");
        JsonNode attributes = meta.path("attribute");
        JsonNode operators = meta.path("operator");
        assertEquals(2, entities.size());
        Set<Long> entityIds = new HashSet<>();
        Set<String> entityNames = new HashSet<>();
        for (JsonNode entity : entities) {
            assertTrue(entityIds.add(entity.path("id").asLong()));
            assertTrue(entityNames.add(entity.path("name").asText()));
            assertEquals(30, entity.path("ttl").path("expire_after").asInt());
            assertEquals("toYYYYMM(zenvis_insert_time)", entity.path("auto_create").path("partition_by").asText());
            assertTrue(entity.path("table_name").asText().startsWith("zenvis.node_manager_"));
        }
        assertEquals(Set.of("node_manager_metric_sample", "node_manager_heartbeat_event"), entityNames);
        Set<Long> attributeIds = new HashSet<>();
        Set<String> operatorNames = new HashSet<>();
        for (JsonNode operator : operators) {
            operatorNames.add(operator.path("name").asText());
        }
        for (JsonNode attribute : attributes) {
            assertTrue(attributeIds.add(attribute.path("id").asLong()), "duplicate attribute id");
            assertTrue(entityNames.contains(attribute.path("entity").asText()));
            for (JsonNode operator : attribute.path("operators")) {
                assertTrue(operatorNames.contains(operator.asText()), "unknown operator " + operator.asText());
            }
            long id = attribute.path("id").asLong();
            assertTrue((id >= 96011001 && id <= 96011021) || (id >= 96011031 && id <= 96011040));
        }
        assertEquals(11, operators.size());
    }

    @Test
    void migrationOwnedTablesAndMenuFilesMatch() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        Path migrations = plugin.resolve("03_api/migrations/mysql");
        String v001 = Files.readString(migrations.resolve("V001__init_node_manager_1_0_0.sql"));
        try (Stream<Path> files = Files.list(migrations)) {
            assertEquals(Set.of("V001__init_node_manager_1_0_0.sql", "owned-tables.json"),
                    files.map(path -> path.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
        JsonNode owned = MAPPER.readTree(plugin.resolve("03_api/migrations/mysql/owned-tables.json").toFile());
        Set<String> created = new HashSet<>();
        Matcher matcher = Pattern.compile("CREATE TABLE IF NOT EXISTS (t_nm_[a-z_]+)")
                .matcher(v001);
        while (matcher.find()) {
            created.add(matcher.group(1));
        }
        Set<String> declared = new HashSet<>();
        owned.path("tables").forEach(node -> declared.add(node.asText()));
        assertEquals(12, declared.size());
        assertEquals(declared, created);
        assertTrue(v001.contains("record_type VARCHAR(16) NOT NULL DEFAULT 'DEFINITION'"));
        assertTrue(v001.contains("task_type VARCHAR(32) NOT NULL"));
        assertTrue(v001.contains("progress_percent INT NOT NULL DEFAULT 0"));
        assertTrue(v001.contains("result_json MEDIUMTEXT"));
        assertTrue(v001.contains("ip_address VARCHAR(64)"));
        assertTrue(v001.contains("memory_total_bytes BIGINT"));
        assertTrue(v001.contains("CREATE TABLE IF NOT EXISTS t_nm_task_event"));
        assertTrue(v001.contains("CREATE TABLE IF NOT EXISTS t_nm_file"));
        assertTrue(v001.contains("owner_task_uid VARCHAR(64)"));
        assertFalse(v001.contains("ALTER TABLE"));
        assertFalse(v001.contains("RENAME TO"));
        assertFalse(v001.contains("t_nm_audit"));
        assertFalse(v001.contains("t_nm_upload"));

        JsonNode menu = MAPPER.readTree(plugin.resolve("06_menu/config.json").toFile());
        assertEquals(2, menu.size());
        assertEquals("节点管理器配置", menu.get(0).path("name").asText());
        assertEquals("POLICY_CONFIG", menu.get(0).path("type").asText());
        assertEquals("com.coolxer.plugin.node.manager.app", menu.get(0).path("params").asText());
        assertEquals("节点管理器", menu.get(1).path("name").asText());
        assertEquals("LOW_CODE_APP", menu.get(1).path("type").asText());
        assertEquals("com.coolxer.plugin.node.manager.app", menu.get(1).path("params").asText());
        for (JsonNode item : menu) {
            assertFalse("HTML_PAGE".equals(item.path("type").asText()));
        }
        assertTrue(Files.exists(plugin.resolve("04_ui/html-page/node-manager/webshell.html")));
        assertFalse(Files.exists(plugin.resolve("04_ui/html-page/node-manager/upload.html")));
        assertTrue(Files.exists(plugin.resolve("04_ui/html-page/node-manager/vendor/xtermModule.js")));
        String webshell = Files.readString(plugin.resolve("04_ui/html-page/node-manager/webshell.html"));
        assertTrue(webshell.contains("api('/groups')"));
        assertFalse(webshell.contains("/groups/tree"));

        JsonNode nodeList = MAPPER.readTree(plugin.resolve("04_ui/app/node-list.json").toFile());
        JsonNode terminal = findButton(nodeList, "终端");
        assertNotNull(terminal, "missing terminal action in node list");
        assertEquals("url", terminal.path("actionType").asText());
        assertTrue(terminal.path("url").asText().contains("webshell.html?node_id=${id}"));
        assertTrue(terminal.path("blank").asBoolean());

        JsonNode site = MAPPER.readTree(plugin.resolve("04_ui/app/site.json").toFile());
        JsonNode children = site.path("data").path("pages").get(1).path("children");
        for (JsonNode page : children) {
            String schema = page.path("schemaApi").asText();
            String file = schema.substring(schema.indexOf("file_name=") + "file_name=".length());
            assertTrue(Files.exists(plugin.resolve("04_ui/app").resolve(file)), "missing " + file);
        }
    }

    @Test
    void settingsAreEmbeddedInNodeManagementDialog() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode site = MAPPER.readTree(plugin.resolve("04_ui/app/site.json").toFile());
        JsonNode children = site.path("data").path("pages").get(1).path("children");
        boolean separateSettingsPage = false;
        for (JsonNode page : children) {
            if ("/settings".equals(page.path("url").asText())
                    || page.path("schemaApi").asText().contains("settings.json")) {
                separateSettingsPage = true;
            }
        }
        assertFalse(separateSettingsPage);

        JsonNode nodeList = MAPPER.readTree(plugin.resolve("04_ui/app/node-list.json").toFile());
        assertTrue(nodeList.toString().contains("file_name=settings.json"));
        JsonNode settings = MAPPER.readTree(plugin.resolve("04_ui/app/settings.json").toFile());
        assertEquals("tabs", settings.path("type").asText());
        assertEquals(3, settings.path("tabs").size());
        assertEquals("运行参数", settings.path("tabs").get(0).path("title").asText());
        assertEquals("组别", settings.path("tabs").get(1).path("title").asText());
        assertEquals("标签", settings.path("tabs").get(2).path("title").asText());
        assertTrue(settings.toString().contains("/zenvis/api/v1/plugin/com.coolxer.plugin.node.manager/groups\""));
    }

    @Test
    void nodeDetailExposesOneClickDeployCommands() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode nodeList = MAPPER.readTree(plugin.resolve("04_ui/app/node-list.json").toFile());

        JsonNode panel = findPanelByTitle(nodeList, "Agent 部署");
        assertNotNull(panel, "missing Agent 部署 panel");
        String schema = panel.toString();
        assertTrue(schema.contains("/nodes/${id}/deploy-commands"));
        assertTrue(schema.contains("${security_note}"));
        assertTrue(schema.contains("--force"));

        JsonNode copy = findButton(panel, "复制命令");
        assertNotNull(copy, "missing deploy command copy button");
        assertEquals("copy", copy.path("actionType").asText());
        assertEquals("${install_command}", copy.path("content").asText());
    }

    @Test
    void taskCenterSeparatesDefinitionsRunsAndInlineFiles() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode taskList = MAPPER.readTree(plugin.resolve("04_ui/app/task-list.json").toFile());
        assertEquals("任务中心", taskList.path("title").asText());
        JsonNode tabs = taskList.path("body").get(0).path("tabs");
        assertEquals(2, tabs.size());
        assertEquals("任务定义", tabs.get(0).path("title").asText());
        assertEquals("执行记录", tabs.get(1).path("title").asText());
        String schema = taskList.toString();
        assertTrue(schema.contains("创建任务"));
        assertTrue(schema.contains("/tasks/definitions"));
        assertTrue(schema.contains("/tasks/runs"));
        assertTrue(schema.contains("schedule_mode"));
        assertTrue(schema.contains("scheduled_time"));
        assertTrue(schema.contains("FILE_DISTRIBUTION"));
        assertTrue(schema.contains("\"type\":\"input-file\""));
        assertTrue(schema.contains("/files/chunk/start"));
        assertTrue(schema.contains("/files/chunk/part"));
        assertTrue(schema.contains("/files/chunk/complete"));
        assertTrue(schema.contains("\"type\":\"timeline\""));
        assertTrue(schema.contains("节点执行详情"));
        assertTrue(schema.contains("${item.stdout_text}"));
        assertTrue(schema.contains("${item.stderr_text}"));
        assertFalse(schema.contains("节点结果："));
        assertFalse(schema.contains("\"label\":\"查看\""));
        assertFalse(schema.contains("新建周期任务"));
        assertFalse(schema.contains("文件暂存"));

        JsonNode settings = MAPPER.readTree(plugin.resolve("04_ui/app/settings.json").toFile());
        assertFalse(settings.toString().contains("task_retention_days"));
        assertFalse(settings.toString().contains("staging_retention_days"));
        assertTrue(settings.toString().contains("任务文件桶"));
    }

    @Test
    void nodeFormsSubmitTagIdsAsArray() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode nodeList = MAPPER.readTree(plugin.resolve("04_ui/app/node-list.json").toFile());

        JsonNode createForm = findFormByName(nodeList, "nm-node-create-form");
        assertNotNull(createForm, "missing node create form");
        assertTagIdsArrayContract(createForm, "create");

        JsonNode updateForm = findFormByApi(nodeList, "/nodes/update");
        assertNotNull(updateForm, "missing node update form");
        assertTagIdsArrayContract(updateForm, "update");
    }

    @Test
    void nodeListShowsColoredTagsAndRemovesBulkActions() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode nodeList = MAPPER.readTree(plugin.resolve("04_ui/app/node-list.json").toFile());
        JsonNode crud = nodeList.path("body").get(0);

        String adaptor = crud.path("api").path("adaptor").asText();
        assertTrue(adaptor.contains("tags_html"));
        assertTrue(adaptor.contains("border:1px solid"));
        assertTrue(adaptor.contains("esc(t&&t.name)"));

        JsonNode tagsColumn = null;
        for (JsonNode column : crud.path("columns")) {
            if ("tags".equals(column.path("name").asText())) {
                tagsColumn = column;
                break;
            }
        }
        assertNotNull(tagsColumn, "missing tags column");
        assertEquals("${tags_html|raw}", tagsColumn.path("tpl").asText());

        assertNull(findButton(nodeList, "批量操作"), "bulk operation button must be removed");
        assertFalse(nodeList.toString().contains("/nodes/bulk"));
    }

    private static void assertTagIdsArrayContract(JsonNode form, String formName) {
        JsonNode tagSelect = null;
        for (JsonNode field : form.path("body")) {
            if ("tag_ids".equals(field.path("name").asText())) {
                tagSelect = field;
                break;
            }
        }
        assertNotNull(tagSelect, "missing tag_ids in " + formName + " form");
        assertTrue(tagSelect.path("multiple").asBoolean(), "tag_ids must be multiple in " + formName + " form");
        assertFalse(tagSelect.path("joinValues").asBoolean(true),
                "tag_ids must not be joined into a string in " + formName + " form");
        assertTrue(tagSelect.path("extractValue").asBoolean(false),
                "tag_ids must submit plain values in " + formName + " form");
    }

    private static JsonNode findFormByName(JsonNode node, String name) {
        if (node == null) {
            return null;
        }
        if ("form".equals(node.path("type").asText()) && name.equals(node.path("name").asText())) {
            return node;
        }
        Iterator<JsonNode> children = node.elements();
        while (children.hasNext()) {
            JsonNode found = findFormByName(children.next(), name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static JsonNode findPanelByTitle(JsonNode node, String title) {
        if (node == null) {
            return null;
        }
        if ("panel".equals(node.path("type").asText()) && title.equals(node.path("title").asText())) {
            return node;
        }
        Iterator<JsonNode> children = node.elements();
        while (children.hasNext()) {
            JsonNode found = findPanelByTitle(children.next(), title);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static JsonNode findFormByApi(JsonNode node, String apiSuffix) {
        if (node == null) {
            return null;
        }
        if ("form".equals(node.path("type").asText()) && node.path("api").asText().endsWith(apiSuffix)) {
            return node;
        }
        Iterator<JsonNode> children = node.elements();
        while (children.hasNext()) {
            JsonNode found = findFormByApi(children.next(), apiSuffix);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static JsonNode findButton(JsonNode node, String label) {
        if (node == null) {
            return null;
        }
        if ("button".equals(node.path("type").asText()) && label.equals(node.path("label").asText())) {
            return node;
        }
        Iterator<JsonNode> children = node.elements();
        while (children.hasNext()) {
            JsonNode found = findButton(children.next(), label);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
