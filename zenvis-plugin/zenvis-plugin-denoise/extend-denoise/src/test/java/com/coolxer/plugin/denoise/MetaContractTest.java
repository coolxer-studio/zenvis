package com.coolxer.plugin.denoise;

import com.coolxer.plugin.denoise.service.ConditionEvaluator;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private static final Path PLUGIN = Path.of("..", "plugin-denoise");

    private static final Set<String> SUPPORTED_OPERATORS = Set.of(
            "equal", "notequal", "isnull", "isnotnull", "match",
            "greatthan", "greatequalthan", "lessthan", "lessequalthan",
            "between", "in");

    @Test
    void metaEntitiesAndAttributesAreConsistent() throws IOException {
        JsonNode meta = JsonSupport.readTree(Files.readString(PLUGIN.resolve("01_meta/meta-denoise.json")));
        JsonNode btwMeta = JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("01_meta/meta-denoise-btw-raw.json")));
        List<JsonNode> entities = new ArrayList<>();
        meta.get("entity").forEach(entities::add);
        btwMeta.get("entity").forEach(entities::add);
        List<JsonNode> attributes = new ArrayList<>();
        meta.get("attribute").forEach(attributes::add);
        btwMeta.get("attribute").forEach(attributes::add);
        assertEquals(7, entities.size());
        assertEquals(3, meta.get("entity").size());
        assertEquals(Set.of(9501, 9502, 9503), Set.of(
                meta.get("entity").get(0).path("id").asInt(),
                meta.get("entity").get(1).path("id").asInt(),
                meta.get("entity").get(2).path("id").asInt()));
        assertEquals(89, meta.get("attribute").size());
        assertEquals(281, btwMeta.get("attribute").size());

        Map<Integer, String> entityNames = new LinkedHashMap<>();
        for (JsonNode entity : entities) {
            entityNames.put(entity.path("id").asInt(), entity.path("name").asText());
        }
        assertEquals(Set.of(9501, 9502, 9503, 9504, 9505, 9506, 9507),
                entityNames.keySet());
        assertFalse(entityNames.containsValue("denoise_filtered_event"));
        assertNull(findAttribute(attributes, "denoise_raw_event", "event_json"));
        assertNull(findAttribute(attributes, "denoise_event_decision", "processed_marker_id"));
        assertNull(findAttribute(attributes, "denoise_event_decision", "force_escalate"));
        assertNull(findAttribute(attributes, "denoise_result", "force_escalate"));

        Set<Long> attributeIds = new HashSet<>();
        Map<String, Set<String>> namesByEntity = new LinkedHashMap<>();
        for (JsonNode attribute : attributes) {
            long id = attribute.path("id").asLong();
            assertTrue(attributeIds.add(id), "duplicate attribute id " + id);
            String entity = attribute.path("entity").asText();
            assertTrue(entityNames.containsValue(entity), "unknown entity " + entity);
            long base = entityId(entityNames, entity) * 100L;
            assertTrue(id >= base && id < base + 100,
                    "attribute id " + id + " must use entity prefix " + base);
            String name = attribute.path("name").asText();
            assertTrue(namesByEntity.computeIfAbsent(entity, key -> new HashSet<>()).add(name),
                    "duplicate attribute " + entity + "." + name);
        }

        for (JsonNode entity : meta.get("entity")) {
            String entityName = entity.path("name").asText();
            String sortColumn = entity.path("sort_column").asText();
            int ttlExpire = entity.path("auto_create").path("ttl").path("expire_after").asInt();
            String ttlColumn = entity.path("auto_create").path("ttl").path("column").asText();
            assertTrue(ttlExpire > 0, entityName + " ttl");
            assertTrue(hasAttribute(attributes, entityName, sortColumn), entityName + " sort column");
            assertTrue(hasAttribute(attributes, entityName, ttlColumn), entityName + " ttl column");
            for (JsonNode attribute : attributes) {
                if (entityName.equals(attribute.path("entity").asText())
                        && ttlColumn.equals(attribute.path("name").asText())) {
                    assertTrue(attribute.path("column_type").asText().startsWith("DateTime"),
                            entityName + " ttl column must be DateTime");
                }
            }
        }

        String[] btwTables = {
                "denoise_btw_0001_controlled_event",
                "denoise_btw_0002_security_threat_event",
                "denoise_btw_0003_propagation_event",
                "denoise_btw_0004_topic_event"
        };
        String[] btwTimes = {"found_time", "found_time", "found_time", "event_time"};
        int[] btwFieldCounts = {74, 74, 79, 54};
        for (int index = 0; index < btwTables.length; index++) {
            String table = btwTables[index];
            JsonNode entity = findEntity(entities, table);
            assertNotNull(entity, table);
            long count = attributes.stream()
                    .filter(attribute -> table.equals(attribute.path("entity").asText()))
                    .count();
            assertEquals(btwFieldCounts[index], count, table + " attribute count");
            JsonNode autoCreate = entity.path("auto_create");
            assertEquals("MergeTree()", autoCreate.path("engine").asText(), table);
            assertEquals("toYYYYMM(zenvis_insert_time)", autoCreate.path("partition_by").asText(), table);
            assertEquals(2, autoCreate.path("order_by").size(), table);
            assertEquals("event_id", autoCreate.path("order_by").get(0).asText(), table);
            assertEquals(btwTimes[index], autoCreate.path("order_by").get(1).asText(), table);
            assertFalse(autoCreate.has("ttl"), table + " must not define ttl");
            assertTrue(hasAttribute(attributes, table, entity.path("sort_column").asText()),
                    table + " sort column");
            JsonNode timeAttribute = findAttribute(attributes, table, btwTimes[index]);
            assertNotNull(timeAttribute, table + " business time");
            assertEquals("DateTime", timeAttribute.path("column_type").asText(), table + " business time");
        }
        assertEquals("Array(String)", findAttribute(attributes,
                "denoise_btw_0001_controlled_event", "payload").path("column_type").asText());
        assertEquals("json", findAttribute(attributes,
                "denoise_btw_0002_security_threat_event", "event_extend_info").path("column_type").asText());
        assertEquals("json", findAttribute(attributes,
                "denoise_btw_0004_topic_event", "detail_info").path("column_type").asText());
        assertEquals("Nullable(DateTime)", findAttribute(attributes,
                "denoise_btw_0002_security_threat_event", "start_time").path("column_type").asText());

        assertDenoiseLink(attributes, "denoise_btw_0001_controlled_event", "event_id",
                "detail?entity=denoise_btw_0001_controlled_event&record_id={zenvis_id}");
        assertDenoiseLink(attributes, "denoise_btw_0002_security_threat_event", "event_id",
                "detail?entity=denoise_btw_0002_security_threat_event&record_id={zenvis_id}");
        assertDenoiseLink(attributes, "denoise_btw_0003_propagation_event", "event_id",
                "detail?entity=denoise_btw_0003_propagation_event&record_id={zenvis_id}");
        assertDenoiseLink(attributes, "denoise_btw_0004_topic_event", "event_id",
                "detail?entity=denoise_btw_0004_topic_event&record_id={zenvis_id}");
        assertDenoiseLink(attributes, "denoise_btw_0001_controlled_event", "src_ip",
                "ip-statistics?ip={src_ip}");
        assertDenoiseLink(attributes, "denoise_btw_0004_topic_event", "dest_ip",
                "ip-statistics?ip={dest_ip}");
        JsonNode malwareName = findAttribute(
                attributes, "denoise_btw_0003_propagation_event", "malware_name");
        assertNotNull(malwareName);
        assertTrue(malwareName.path("link_template").asText().contains(
                "/zenvis/api/v1/minio/download?objectName=denoise/1002/{malware_md5}.tar.gz"
                        + "&bucket=denoise-attachments"));

        for (JsonNode attribute : attributes) {
            for (JsonNode operator : attribute.path("operators")) {
                assertTrue(SUPPORTED_OPERATORS.contains(operator.asText()),
                        attribute.path("entity").asText() + "." + attribute.path("name").asText()
                                + " uses unsupported operator " + operator.asText());
            }
        }
    }

    @Test
    void allPluginJsonParsesAndSiteReferencesExist() throws IOException {
        List<Path> jsonFiles = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(PLUGIN)) {
            stream.filter(path -> path.toString().endsWith(".json"))
                    .filter(path -> !path.toString().contains("/03_api/"))
                    .forEach(jsonFiles::add);
        }
        assertFalse(jsonFiles.isEmpty());
        for (Path jsonFile : jsonFiles) {
            assertNotNull(JsonSupport.readTree(Files.readString(jsonFile)), jsonFile.toString());
        }

        JsonNode manifest = JsonSupport.readTree(Files.readString(PLUGIN.resolve("index.json")));
        assertEquals("日志降噪", manifest.path("name").asText());
        String description = manifest.path("description").asText();
        assertTrue(description.contains("多源异构"));
        assertTrue(description.contains("日志降噪提纯"));

        JsonNode site = JsonSupport.readTree(Files.readString(PLUGIN.resolve("04_ui/app/site.json")));
        JsonNode pages = site.path("data").path("pages");
        assertEquals(2, pages.size());
        JsonNode children = pages.get(1).path("children");
        assertEquals(7, children.size());
        boolean taskPageFound = false;
        for (JsonNode page : children) {
            taskPageFound = taskPageFound || "降噪任务".equals(page.path("label").asText());
            String schemaApi = page.path("schemaApi").asText();
            String fileName = schemaApi.substring(schemaApi.indexOf("file_name=") + "file_name=".length());
            assertTrue(Files.isRegularFile(PLUGIN.resolve("04_ui/app/" + fileName)), fileName);
        }
        assertTrue(taskPageFound);
        assertFalse(Files.exists(PLUGIN.resolve("04_ui/app/suppression-list.json")));
        assertFalse(children.toString().contains("suppression-list.json"));
        assertFalse(Files.exists(PLUGIN.resolve("04_ui/app/marker-list.json")));
        assertFalse(children.toString().contains("marker-list.json"));
        assertFalse(Files.exists(PLUGIN.resolve("04_ui/app/priority-queue.json")));
        assertFalse(children.toString().contains("priority-queue.json"));
        String resultPage = Files.readString(PLUGIN.resolve("04_ui/app/result-list.json"));
        assertTrue(resultPage.contains("\"name\": \"source_name\""));
        assertTrue(resultPage.contains("\"name\": \"priority_reason\""));
        String staticPage = Files.readString(PLUGIN.resolve("04_ui/app/static-rule-list.json"));
        assertTrue(staticPage.contains("\"title\": \"白名单规则\""));
        assertTrue(staticPage.contains("\"title\": \"命中审计\""));
        assertTrue(staticPage.contains("static_rule_id=${id}"));
        assertTrue(staticPage.contains("WHITELIST_FINGERPRINT"));
        assertTrue(staticPage.contains("WHITELIST_EVENT_UID"));
        assertTrue(staticPage.contains("ttl_seconds"));
        assertTrue(staticPage.contains("/rules/${id}/revoke"));
        assertTrue(Files.isRegularFile(PLUGIN.resolve("04_ui/detail-event/index.json")));
        assertTrue(Files.isRegularFile(PLUGIN.resolve("04_ui/detail-result/index.json")));
        assertTrue(Files.isRegularFile(PLUGIN.resolve("04_ui/detail-run/index.json")));
        String eventDetail = Files.readString(PLUGIN.resolve("04_ui/detail-event/index.json"));
        String resultDetail = Files.readString(PLUGIN.resolve("04_ui/detail-result/index.json"));
        assertTrue(resultDetail.contains("六维研判"));
        assertTrue(resultDetail.contains("聚合明细"));
        assertTrue(resultDetail.contains("实体覆盖对比"));
        assertFalse(resultDetail.contains("成员事件ID样本"));
        assertFalse(resultDetail.contains("member_uid_rows"));
        assertTrue(resultDetail.contains("score_view.chart_option"));
        assertTrue(resultDetail.contains("aggregate_view.breadth_option"));
        assertTrue(resultDetail.contains("radar"));
        assertTrue(resultDetail.contains("影响广度"));
        assertTrue(resultDetail.contains("ip-statistics?ip="));
        assertFalse(resultDetail.contains("\"type\": \"json\""));
        assertFalse(resultDetail.contains("\"type\":\"json\""));
        assertFalse(resultDetail.contains("score_breakdown|raw"));
        assertFalse(resultDetail.contains("detail_json|raw"));
        Path btwDetail = PLUGIN.resolve("04_ui/detail/index.json");
        Path btwIpStatistics = PLUGIN.resolve("04_ui/ip-statistics/index.json");
        assertTrue(Files.isRegularFile(btwDetail));
        assertTrue(Files.isRegularFile(btwIpStatistics));
        for (Path page : List.of(btwDetail, btwIpStatistics)) {
            String content = Files.readString(page);
            for (int index = 1; index <= 4; index++) {
                assertTrue(content.contains("denoise_btw_000" + index + "_"));
            }
            assertFalse(content.contains("com.coolxer.plugin.btw"));
        }
        assertTrue(Files.readString(btwDetail)
                .contains("com.coolxer.plugin.denoise/payload/base64/decode"));
        assertTrue(Files.readString(PLUGIN.resolve("04_ui/app/run-list.json"))
                .contains("detail-run?run_id="));
        String runPage = Files.readString(PLUGIN.resolve("04_ui/app/run-list.json"));
        assertTrue(runPage.contains("\"title\": \"降噪任务\""));
        assertTrue(runPage.contains("/schedule"));
        assertTrue(runPage.contains("\"title\": \"定时任务配置\""));
        assertFalse(runPage.contains("运行历史"));
        assertFalse(runPage.contains("AUTO 运行"));
        String runDetail = Files.readString(PLUGIN.resolve("04_ui/detail-run/index.json"));
        assertTrue(runDetail.contains("\"title\": \"降噪任务详情\""));
        assertTrue(runDetail.contains("计划时点"));
        assertFalse(runDetail.contains("watermark"));
        assertFalse(runDetail.contains("水位"));

        JsonNode detailPage = JsonSupport.readTree(Files.readString(btwDetail));
        JsonNode detailMeta = JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("01_meta/meta-denoise-btw-raw.json")));
        Map<String, Integer> detailFieldCounts = Map.of(
                "denoise_btw_0001_controlled_event", 74,
                "denoise_btw_0002_security_threat_event", 74,
                "denoise_btw_0003_propagation_event", 79,
                "denoise_btw_0004_topic_event", 54);
        Set<String> platformFields = Set.of("zenvis_id", "zenvis_insert_time");
        Set<String> detailEntities = new HashSet<>();
        Pattern fieldReference = Pattern.compile("\\$\\{([A-Za-z0-9_]+)");
        for (JsonNode service : detailPage.path("body")) {
            if (!"service".equals(service.path("type").asText())) {
                continue;
            }
            String url = service.path("api").path("url").asText();
            int entityStart = url.indexOf("/entity/") + "/entity/".length();
            String entityPath = url.substring(entityStart, url.indexOf("/view"));
            String entity = entityPath.substring(0, entityPath.indexOf('/'));
            assertTrue(detailEntities.add(entity), "duplicate detail service " + entity);
            Integer fieldCount = detailFieldCounts.get(entity);
            assertNotNull(fieldCount, "unexpected detail entity " + entity);

            Set<String> allowedFields = new HashSet<>();
            for (JsonNode attribute : detailMeta.path("attribute")) {
                if (entity.equals(attribute.path("entity").asText())) {
                    allowedFields.add(attribute.path("name").asText());
                }
            }

            int propertyCount = 0;
            for (JsonNode section : service.path("body")) {
                if (!"property".equals(section.path("type").asText())) {
                    continue;
                }
                propertyCount++;
                JsonNode items = section.path("items");
                assertEquals(fieldCount + 2, items.size(), entity + " detail item count");
                for (JsonNode item : items) {
                    Matcher matcher = fieldReference.matcher(item.toString());
                    while (matcher.find()) {
                        String field = matcher.group(1);
                        boolean jsonAlias = field.endsWith("_json")
                                && allowedFields.contains(
                                field.substring(0, field.length() - "_json".length()));
                        assertTrue(platformFields.contains(field)
                                        || allowedFields.contains(field) || jsonAlias,
                                entity + " detail references unknown field " + field);
                    }
                }
            }
            assertEquals(1, propertyCount, entity + " detail section count");
        }
        assertEquals(4, detailEntities.size());

        JsonNode menu = JsonSupport.readTree(Files.readString(PLUGIN.resolve("06_menu/config.json")));
        assertEquals(2, menu.size());
        assertEquals("POLICY_CONFIG", menu.get(0).path("type").asText());
        assertEquals("LOW_CODE_APP", menu.get(1).path("type").asText());
        assertEquals("com.coolxer.plugin.denoise.app", menu.get(0).path("params").asText());
        assertEquals("com.coolxer.plugin.denoise.app", menu.get(1).path("params").asText());

        JsonNode dashboards = JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("05_dashboard/config.json")));
        assertEquals(1, dashboards.size());
        JsonNode dashboard = dashboards.get(0);
        assertEquals("日志降噪态势", dashboard.path("name").asText());
        assertEquals("com.coolxer.plugin.denoise.dashboard.overview", dashboard.path("code").asText());
        assertEquals("HTML_PAGE", dashboard.path("type").asText());
        assertEquals("denoise-overview.html", dashboard.path("html_path").asText());
        assertFalse(dashboard.path("html_path").asText().startsWith("/"));
        assertTrue(Files.isRegularFile(
                PLUGIN.resolve("04_ui/html-page").resolve(dashboard.path("html_path").asText())));
        assertEquals(0, JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("07_mcp/config.json"))).size());
    }

    @Test
    void timeRangeFiltersUseDateTimePickers() throws IOException {
        for (String fileName : List.of("event-list.json", "result-list.json",
                "run-list.json", "static-rule-list.json")) {
            JsonNode page = JsonSupport.readTree(
                    Files.readString(PLUGIN.resolve("04_ui/app/" + fileName)));
            List<JsonNode> timeFilters = new ArrayList<>();
            collectNamedFields(page, Set.of("from", "to"), timeFilters);
            assertEquals(2, timeFilters.size(), fileName);
            for (JsonNode filter : timeFilters) {
                String field = fileName + " " + filter.path("name").asText();
                assertEquals("input-datetime", filter.path("type").asText(), field);
                assertEquals("YYYY-MM-DDTHH:mm:ssZ", filter.path("valueFormat").asText(), field);
                assertEquals("Asia/Shanghai", filter.path("displayTimeZone").asText(), field);
            }
        }
    }

    @Test
    void uiSchemasDoNotExposeAdminWhitelist() throws IOException {
        try (Stream<Path> stream = Files.walk(PLUGIN.resolve("04_ui"))) {
            for (Path jsonFile : stream.filter(path -> path.toString().endsWith(".json")).toList()) {
                String content = Files.readString(jsonFile);
                assertFalse(content.contains("DENOISE_ADMIN_USER_IDS"), jsonFile.toString());
                assertFalse(content.contains("admin_configured"), jsonFile.toString());
            }
        }
    }

    @Test
    void ingestYamlContainsValidationAndDeadLetter() throws IOException {
        String yaml = Files.readString(PLUGIN.resolve("02_push-task/denoise-event-ingest.yaml"));
        Map<String, Object> root = new Yaml().load(yaml);
        assertNotNull(root);
        Map<String, Object> sources = map(root.get("sources"));
        Map<String, Object> transforms = map(root.get("transforms"));
        Map<String, Object> sinks = map(root.get("sinks"));

        Map<String, Object> raw = map(sources.get("denoise_raw"));
        assertEquals("kafka", raw.get("type"));
        assertEquals(List.of("${DENOISE_EVENT_TOPIC:-denoise-event-raw}"), raw.get("topics"));

        Map<String, Object> validate = map(transforms.get("denoise_validate"));
        String source = String.valueOf(validate.get("source"));
        assertTrue(source.contains("parse_timestamp"));
        assertTrue(source.contains("event_uid"));
        assertTrue(source.contains("1048576"));
        assertTrue(source.contains("denoise-event-dead-letter")
                || String.valueOf(map(sinks.get("denoise_dead_letter")).get("topic"))
                .contains("denoise-event-dead-letter"));

        Map<String, Object> clickhouse = map(sinks.get("denoise_clickhouse"));
        assertEquals("denoise_raw_event", clickhouse.get("table"));
        Map<String, Object> dlq = map(sinks.get("denoise_dead_letter"));
        assertEquals("${DENOISE_DLQ_TOPIC:-denoise-event-dead-letter}", dlq.get("topic"));

        List<?> tests = (List<?>) root.get("tests");
        assertEquals(6, tests.size());
        Set<String> names = new HashSet<>();
        for (Object test : tests) {
            assertTrue(names.add(String.valueOf(map(test).get("name"))));
        }
    }

    @Test
    void btwStandardizeYamlConsumesDenoiseRawTopics() throws IOException {
        String yaml = Files.readString(
                PLUGIN.resolve("02_push-task/denoise-btw-file-ingest.yaml"));
        Map<String, Object> root = new Yaml().load(yaml);
        assertNotNull(root);

        Map<String, Object> sources = map(root.get("sources"));
        for (int index = 1; index <= 4; index++) {
            Map<String, Object> source = map(sources.get("denoise_btw_000" + index + "_raw"));
            assertEquals("kafka", source.get("type"));
            assertEquals(List.of("${DENOISE_BTW_RAW_TOPIC_000" + index
                    + ":-denoise-btw-raw-000" + index + "}"), source.get("topics"));
            assertEquals("${DENOISE_BTW_STANDARDIZE_GROUP_000" + index
                    + ":-zenvis-denoise-btw-standardize-000" + index + "}", source.get("group_id"));
            assertEquals("earliest", source.get("auto_offset_reset"));
            assertEquals("bytes", map(source.get("decoding")).get("codec"));
        }

        Map<String, Object> transforms = map(root.get("transforms"));
        int[] fieldCounts = {74, 74, 79, 54};
        for (int index = 1; index <= 4; index++) {
            Map<String, Object> transform = map(transforms.get("denoise_btw_000" + index));
            assertEquals(List.of("denoise_btw_000" + index + "_raw"), transform.get("inputs"));
            String source = String.valueOf(transform.get("source"));
            assertTrue(source.contains("字段数量必须为 " + fieldCounts[index - 1]));
            assertTrue(source.contains("sha2("));
            assertTrue(source.contains("Asia/Shanghai"));
            assertTrue(source.contains("raw_payload"));
            if (index == 2) {
                assertTrue(source.contains("event_extend_info"));
            }
            if (index == 4) {
                assertTrue(source.contains("detail_info"));
            }
        }

        Map<String, Object> sinks = map(root.get("sinks"));
        assertEquals("${DENOISE_EVENT_TOPIC:-denoise-event-raw}",
                map(sinks.get("denoise_btw_standard_events")).get("topic"));
        assertEquals("${DENOISE_FILE_DLQ_TOPIC:-denoise-file-dead-letter}",
                map(sinks.get("denoise_btw_file_dead_letter")).get("topic"));

        List<?> tests = (List<?>) root.get("tests");
        assertEquals(9, tests.size());
        Set<String> names = new HashSet<>();
        for (Object test : tests) {
            assertTrue(names.add(String.valueOf(map(test).get("name"))));
        }
    }

    @Test
    void btwRawYamlMapsFourTypesIntoClickHouseWithDeadLetter() throws IOException {
        String yaml = Files.readString(
                PLUGIN.resolve("02_push-task/denoise-btw-raw-kafka-to-clickhouse.yaml"));
        Map<String, Object> root = new Yaml().load(yaml);
        assertNotNull(root);

        Map<String, Object> sources = map(root.get("sources"));
        Map<String, Object> transforms = map(root.get("transforms"));
        Map<String, Object> sinks = map(root.get("sinks"));
        assertEquals(4, sources.size());
        assertEquals(4, transforms.size());
        assertEquals(5, sinks.size());

        String[] tables = {
                "denoise_btw_0001_controlled_event",
                "denoise_btw_0002_security_threat_event",
                "denoise_btw_0003_propagation_event",
                "denoise_btw_0004_topic_event"
        };
        int[] fieldCounts = {74, 74, 79, 54};
        for (int index = 1; index <= 4; index++) {
            String suffix = "000" + index;
            Map<String, Object> source = map(sources.get("denoise_btw_" + suffix + "_raw"));
            assertEquals("kafka", source.get("type"));
            assertEquals(List.of("${DENOISE_BTW_RAW_TOPIC_" + suffix
                            + ":-denoise-btw-raw-" + suffix + "}"),
                    source.get("topics"));
            assertEquals("${DENOISE_BTW_TABLE_GROUP_" + suffix
                    + ":-zenvis-denoise-btw-clickhouse-" + suffix + "}", source.get("group_id"));
            assertEquals("earliest", source.get("auto_offset_reset"));
            assertEquals("bytes", map(source.get("decoding")).get("codec"));

            Map<String, Object> transform = map(transforms.get("denoise_btw_" + suffix));
            assertEquals(List.of("denoise_btw_" + suffix + "_raw"), transform.get("inputs"));
            String remap = String.valueOf(transform.get("source"));
            assertTrue(remap.contains("字段数量必须为 " + fieldCounts[index - 1]));
            assertTrue(remap.contains("parse_timestamp"));

            Map<String, Object> clickhouse = map(sinks.get("clickhouse_" + suffix));
            assertEquals("clickhouse", clickhouse.get("type"));
            assertEquals(tables[index - 1], clickhouse.get("table"));
            assertEquals(List.of("denoise_btw_" + suffix), clickhouse.get("inputs"));
            assertEquals("${CLICKHOUSE_PASSWORD:-}", map(clickhouse.get("auth")).get("password"));
            assertEquals(true, map(clickhouse.get("healthcheck")).get("enabled"));
            assertEquals(1000, map(clickhouse.get("batch")).get("max_events"));
            assertEquals("disk", map(clickhouse.get("buffer")).get("type"));
        }

        Map<String, Object> dlq = map(sinks.get("denoise_btw_raw_dead_letter"));
        assertEquals("kafka", dlq.get("type"));
        assertEquals("${DENOISE_BTW_RAW_DLQ_TOPIC:-denoise-btw-raw-dead-letter}", dlq.get("topic"));
        assertEquals(List.of("denoise_btw_0001.dropped", "denoise_btw_0002.dropped",
                "denoise_btw_0003.dropped", "denoise_btw_0004.dropped"), dlq.get("inputs"));

        List<?> tests = (List<?>) root.get("tests");
        assertEquals(8, tests.size());
        Set<String> names = new HashSet<>();
        for (Object test : tests) {
            assertTrue(names.add(String.valueOf(map(test).get("name"))));
        }
    }

    @Test
    void pushTaskConfigKeepsTaskIdentityAndAddsRawLoader() throws IOException {
        JsonNode config = JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("02_push-task/config.json")));
        assertEquals(5, config.size());
        assertEquals("denoise-event-ingest.yaml", config.get(0).path("config").asText());
        assertEquals("denoise-btw-file-ingest.yaml", config.get(1).path("config").asText());
        assertEquals("BTW 0001–0004 文件日志接入与标准事件转换",
                config.get(1).path("name").asText());
        assertEquals("denoise-btw-raw-kafka-to-clickhouse.yaml",
                config.get(2).path("config").asText());
        assertEquals("denoise-btw-1002-to-minio.yaml", config.get(3).path("config").asText());
        assertEquals("BTW 1002 样本附件归档 MinIO", config.get(3).path("name").asText());
        assertEquals("denoise-btw-file-to-kafka.yaml", config.get(4).path("config").asText());
        assertEquals("BTW 0001–0004 日志文件转发 Kafka",
                config.get(4).path("name").asText());
        assertTrue(config.get(1).path("description").asText().contains(
                "denoise-btw-raw-0001–0004"));
        assertTrue(config.get(2).path("description").asText().contains(
                "denoise-btw-raw-0001–0004"));
        assertTrue(config.get(3).path("description").asText().contains("/data/jmr/1002"));
        assertTrue(config.get(3).path("description").asText().contains("denoise-attachments"));
        assertTrue(config.get(4).path("description").asText().contains("/data/jmr/0001–0004"));
        assertTrue(config.get(4).path("description").asText().contains("denoise-btw-raw-0001–0004"));
    }

    @Test
    void btwFileToKafkaYamlReadsCsvAndTxtForFourTypes() throws IOException {
        String yaml = Files.readString(
                PLUGIN.resolve("02_push-task/denoise-btw-file-to-kafka.yaml"));
        Map<String, Object> root = new Yaml().load(yaml);
        assertNotNull(root);

        Map<String, Object> sources = map(root.get("sources"));
        Map<String, Object> sinks = map(root.get("sinks"));
        assertEquals(4, sources.size());
        assertEquals(4, sinks.size());

        for (int index = 1; index <= 4; index++) {
            String suffix = "000" + index;
            Map<String, Object> source = map(sources.get("file_" + suffix));
            assertEquals("file", source.get("type"));
            assertEquals(List.of(
                    "/data/jmr/" + suffix + "/**/*.csv",
                    "/data/jmr/" + suffix + "/**/*.txt"), source.get("include"));
            assertEquals("beginning", source.get("read_from"));
            assertFalse(source.containsKey("ignore_older_secs"));
            assertEquals("device_and_inode",
                    map(source.get("fingerprint")).get("strategy"));

            Map<String, Object> sink = map(sinks.get("kafka_" + suffix));
            assertEquals("kafka", sink.get("type"));
            assertEquals(List.of("file_" + suffix), sink.get("inputs"));
            assertEquals("${DENOISE_BTW_RAW_TOPIC_" + suffix
                            + ":-denoise-btw-raw-" + suffix + "}",
                    sink.get("topic"));
            assertEquals("none", sink.get("compression"));
            assertEquals("raw_message", map(sink.get("encoding")).get("codec"));
            assertEquals(true, map(sink.get("acknowledgements")).get("enabled"));
        }
    }

    @Test
    void btw1002AttachmentYamlArchivesStableSamplePackages() throws IOException {
        String yaml = Files.readString(
                PLUGIN.resolve("02_push-task/denoise-btw-1002-to-minio.yaml"));
        Map<String, Object> root = new Yaml().load(yaml);
        assertNotNull(root);

        Map<String, Object> sources = map(root.get("sources"));
        assertEquals(1, sources.size());
        Map<String, Object> source = map(sources.get("denoise_attachment_1002"));
        assertEquals("exec", source.get("type"));
        assertEquals("streaming", source.get("mode"));
        assertEquals(true, map(source.get("streaming")).get("respawn_on_exit"));

        List<?> command = (List<?>) source.get("command");
        assertEquals("bash", command.get(0));
        assertEquals("-c", command.get(1));
        String script = String.valueOf(command.get(2));
        assertTrue(script.contains(
                "BASE=\"${DENOISE_ATTACHMENT_DIR_1002:-/data/jmr/1002}\""));
        assertTrue(script.contains(
                "BUCKET=\"${DENOISE_ATTACHMENT_BUCKET:-denoise-attachments}\""));
        assertTrue(script.contains(
                "KEY_PREFIX=\"${DENOISE_ATTACHMENT_KEY_PREFIX:-denoise}\""));
        assertTrue(script.contains("KEY=\"$$KEY_PREFIX/$$DATA_TYPE/$$UPLOAD_FILENAME\""));
        assertTrue(script.contains("-printf \"%T@ %p\\\\n\""));
        assertTrue(script.contains("sleep 5"));
        assertTrue(script.contains("curl --request PUT"));
        assertTrue(script.contains("--aws-sigv4"));
        assertTrue(script.contains("Content-Type: application/gzip"));
        assertTrue(script.contains("mkdir -p \"$$DIRNAME/.uploaded\""));
        assertTrue(script.contains("mv \"$$FILE\" \"$$DIRNAME/.uploaded/\""));
        assertTrue(script.contains("while true; do"));
        assertTrue(script.contains("process_once"));
        assertTrue(script.contains("sleep 10"));
        assertFalse(script.contains("tar -xzf"));
        assertFalse(script.contains("/data/jmr/1001"));

        Map<String, Object> archiveLog = map(map(root.get("transforms")).get("archive_log"));
        assertEquals(List.of("denoise_attachment_1002"), archiveLog.get("inputs"));
        assertTrue(String.valueOf(archiveLog.get("source")).contains("del(.command)"));

        Map<String, Object> console = map(map(root.get("sinks")).get("log_console"));
        assertEquals("console", console.get("type"));
        assertEquals(List.of("archive_log"), console.get("inputs"));

        List<?> tests = (List<?>) root.get("tests");
        assertEquals(1, tests.size());
        assertEquals("归档日志仅保留上传结果",
                String.valueOf(map(tests.get(0)).get("name")));
    }

    @Test
    void mysqlMigrationsCoverAllRuntimeTables() throws IOException {
        Path migration = PLUGIN.resolve("03_api/migrations/mysql/V001__init_denoise_1_0_0.sql");
        assertTrue(Files.isRegularFile(migration));
        String migrations = Files.readString(migration);
        for (String table : List.of("t_denoise_rule", "t_denoise_score_profile",
                "t_denoise_run", "t_denoise_schedule",
                "t_denoise_worker_lease", "t_denoise_audit")) {
            assertTrue(migrations.contains(table), table);
        }
        Set<String> createdTables = new HashSet<>();
        Matcher tableMatcher = Pattern.compile("CREATE TABLE IF NOT EXISTS\\s+(\\w+)")
                .matcher(migrations);
        while (tableMatcher.find()) {
            createdTables.add(tableMatcher.group(1));
        }
        assertEquals(Set.of("t_denoise_rule", "t_denoise_score_profile", "t_denoise_run",
                        "t_denoise_schedule", "t_denoise_worker_lease", "t_denoise_audit"),
                createdTables);
        assertTrue(migrations.contains("\"p0\":85"));
        assertTrue(migrations.contains("\"p1\":70"));
        assertTrue(migrations.contains("\"p2\":50"));
        assertTrue(migrations.contains("rule_config"));
        assertTrue(migrations.contains("revoked_at"));
        assertTrue(migrations.contains("scheduled_for"));
        assertTrue(migrations.contains("cron_expression"));
        assertFalse(migrations.contains("t_denoise_processed_marker"));
        assertFalse(migrations.contains("t_denoise_watermark"));
        assertFalse(migrations.contains("watermark_"));
        assertFalse(migrations.contains("denoise_filtered_event"));
        try (Stream<Path> files = Files.list(PLUGIN.resolve("03_api/migrations/mysql"))) {
            assertEquals(List.of("V001__init_denoise_1_0_0.sql"),
                    files.filter(path -> path.toString().endsWith(".sql"))
                            .map(path -> path.getFileName().toString())
                            .sorted()
                            .toList());
        }
        JsonNode owned = JsonSupport.readTree(
                Files.readString(PLUGIN.resolve("03_api/migrations/mysql/owned-tables.json")));
        assertEquals(Set.of("t_denoise_rule", "t_denoise_score_profile", "t_denoise_run",
                        "t_denoise_schedule", "t_denoise_worker_lease", "t_denoise_audit"),
                new HashSet<>(JsonSupport.mapper().convertValue(owned.get("tables"), List.class)));
    }

    @Test
    void builtInWhitelistRulesUseValidConditions() throws IOException {
        String sql = Files.readString(
                PLUGIN.resolve("03_api/migrations/mysql/V001__init_denoise_1_0_0.sql"));

        assertTrue(sql.contains("'STATIC', 'WHITELIST_CUSTOM', '默认-内网低危成功事件白名单'"));
        assertTrue(sql.contains("'STATIC', 'WHITELIST_CUSTOM', '默认-本地回环低危事件白名单'"));
        assertTrue(sql.contains("'STATIC', 'WHITELIST_RULE',"));
        assertTrue(sql.contains("'STATIC', 'WHITELIST_IP',"));

        String internal = "{\"logic\":\"AND\",\"conditions\":["
                + "{\"field\":\"src_ip\",\"op\":\"cidr\",\"value\":"
                + "[\"10.0.0.0/8\",\"172.16.0.0/12\",\"192.168.0.0/16\"]},"
                + "{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]},"
                + "{\"field\":\"outcome\",\"op\":\"equal\",\"value\":\"success\",\"ignore_case\":true}]}";
        String loopback = "{\"logic\":\"AND\",\"conditions\":["
                + "{\"field\":\"src_ip\",\"op\":\"cidr\",\"value\":\"127.0.0.0/8\"},"
                + "{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]}]}";
        String rule = "{\"logic\":\"AND\",\"conditions\":["
                + "{\"field\":\"rule_id\",\"op\":\"in\","
                + "\"value\":[\"CS038501010500000000000100033068\"]}]}";
        String targets = "{\"logic\":\"OR\",\"conditions\":["
                + "{\"field\":\"src_ip\",\"op\":\"cidr\","
                + "\"value\":[\"211.139.3.172/32\",\"117.187.9.94/32\"]},"
                + "{\"field\":\"dst_ip\",\"op\":\"cidr\","
                + "\"value\":[\"211.139.3.172/32\",\"117.187.9.94/32\"]}]}";
        assertTrue(sql.contains(internal));
        assertTrue(sql.contains(loopback));
        assertTrue(sql.contains(rule));
        assertTrue(sql.contains(targets));
        assertTrue(sql.contains("\"direction\":\"either\""));

        ConditionEvaluator evaluator = new ConditionEvaluator();
        evaluator.validate(internal);
        evaluator.validate(loopback);
        evaluator.validate(rule);
        evaluator.validate(targets);
    }

    @Test
    void temporalColumnsAndPagesPinAsiaShanghai() throws IOException {
        JsonNode meta = JsonSupport.readTree(Files.readString(PLUGIN.resolve("01_meta/meta-denoise.json")));
        Set<String> temporalColumns = new HashSet<>();
        for (JsonNode attribute : meta.get("attribute")) {
            String columnType = attribute.path("column_type").asText();
            if (!columnType.startsWith("DateTime64")) {
                continue;
            }
            String name = attribute.path("entity").asText() + "." + attribute.path("name").asText();
            assertEquals("DateTime64(3, 'Asia/Shanghai')", columnType, name);
            temporalColumns.add(name);
        }
        assertEquals(9, temporalColumns.size());

        try (Stream<Path> stream = Files.walk(PLUGIN.resolve("04_ui"))) {
            for (Path jsonFile : stream.filter(path -> path.toString().endsWith(".json")).toList()) {
                String content = Files.readString(jsonFile);
                if (!content.contains("\"type\": \"datetime\"")) {
                    continue;
                }
                assertTrue(content.contains("\"displayTimeZone\": \"Asia/Shanghai\""),
                        jsonFile + " must render datetimes in Asia/Shanghai");
            }
        }
        assertFalse(Files.exists(PLUGIN.resolve(
                "03_api/migrations/clickhouse/V001__shift_denoise_time_to_asia_shanghai.sql")));
    }

    private void collectNamedFields(JsonNode node, Set<String> names, List<JsonNode> result) {
        if (node.isObject()) {
            if (names.contains(node.path("name").asText()) && node.has("type")) {
                result.add(node);
            }
            node.elements().forEachRemaining(child -> collectNamedFields(child, names, result));
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectNamedFields(child, names, result);
            }
        }
    }

    private int entityId(Map<Integer, String> entities, String name) {
        return entities.entrySet().stream()
                .filter(entry -> entry.getValue().equals(name))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    private boolean hasAttribute(List<JsonNode> attributes, String entity, String name) {
        for (JsonNode attribute : attributes) {
            if (entity.equals(attribute.path("entity").asText())
                    && name.equals(attribute.path("name").asText())) {
                return true;
            }
        }
        return false;
    }

    private JsonNode findEntity(List<JsonNode> entities, String name) {
        return entities.stream()
                .filter(entity -> name.equals(entity.path("name").asText()))
                .findFirst()
                .orElse(null);
    }

    private JsonNode findAttribute(List<JsonNode> attributes, String entity, String name) {
        return attributes.stream()
                .filter(attribute -> entity.equals(attribute.path("entity").asText())
                        && name.equals(attribute.path("name").asText()))
                .findFirst()
                .orElse(null);
    }

    private void assertDenoiseLink(List<JsonNode> attributes, String entity, String attribute,
                                   String expected) {
        JsonNode node = findAttribute(attributes, entity, attribute);
        assertNotNull(node, entity + "." + attribute);
        String link = node.path("link_template").asText();
        assertTrue(link.startsWith(
                        "/#/service/low-code-page/com.coolxer.plugin.denoise."),
                entity + "." + attribute + " link " + link);
        assertTrue(link.contains(expected), entity + "." + attribute + " link " + link);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }
}
