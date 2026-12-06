package com.coolxer.plugin.node.manager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetaContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void packageMetadataMatchesDirectoryAndVersion() throws Exception {
        Path plugin = Path.of("..", "plugin-node-manager");
        JsonNode index = MAPPER.readTree(plugin.resolve("index.json").toFile());
        assertEquals("com.coolxer.plugin.node.manager", index.path("package_name").asText());
        assertEquals("1.2.0", index.path("version").asText());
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
        String v001 = Files.readString(plugin.resolve("03_api/migrations/mysql/V001__init_node_manager_1_0_0.sql"));
        String v002 = Files.readString(plugin.resolve("03_api/migrations/mysql/V002__init_node_credential_1_0_0.sql"));
        String v003 = Files.readString(plugin.resolve("03_api/migrations/mysql/V003__refactor_task_schedule_drop_audit_1_2_0.sql"));
        JsonNode owned = MAPPER.readTree(plugin.resolve("03_api/migrations/mysql/owned-tables.json").toFile());
        Set<String> created = new HashSet<>();
        Matcher matcher = Pattern.compile("CREATE TABLE IF NOT EXISTS (t_nm_[a-z_]+)").matcher(v001 + v002 + v003);
        while (matcher.find()) {
            created.add(matcher.group(1));
        }
        created.remove("t_nm_audit");
        Set<String> declared = new HashSet<>();
        owned.path("tables").forEach(node -> declared.add(node.asText()));
        assertEquals(11, declared.size());
        assertEquals(declared, created);
        assertTrue(v003.contains("ADD COLUMN cron_expr VARCHAR(128)"));
        assertTrue(v003.contains("DROP TABLE IF EXISTS t_nm_audit"));

        JsonNode menu = MAPPER.readTree(plugin.resolve("06_menu/config.json").toFile());
        assertEquals(2, menu.size());
        assertEquals("LOW_CODE_APP", menu.get(0).path("type").asText());
        assertEquals("HTML_PAGE", menu.get(1).path("type").asText());
        assertTrue(menu.get(1).path("params").asText()
                .endsWith("/node-manager/webshell.html"));
        assertTrue(Files.exists(plugin.resolve("04_ui/html-page/node-manager/webshell.html")));
        assertTrue(Files.exists(plugin.resolve("04_ui/html-page/node-manager/upload.html")));
        assertTrue(Files.exists(plugin.resolve("04_ui/html-page/node-manager/vendor/xtermModule.js")));

        JsonNode site = MAPPER.readTree(plugin.resolve("04_ui/app/site.json").toFile());
        JsonNode children = site.path("data").path("pages").get(1).path("children");
        for (JsonNode page : children) {
            String schema = page.path("schemaApi").asText();
            String file = schema.substring(schema.indexOf("file_name=") + "file_name=".length());
            assertTrue(Files.exists(plugin.resolve("04_ui/app").resolve(file)), "missing " + file);
        }
    }
}
