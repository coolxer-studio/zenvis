package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.FileCompletePart;
import com.coolxer.plugin.node.manager.model.ApiModels.FileCompleteRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.FileStartView;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadView;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadServiceTest {

    private FakeUploadRepository repository;
    private FakeStorage storage;
    private FakeSettings settings;
    private UploadService service;

    @BeforeEach
    void setUp() {
        repository = new FakeUploadRepository();
        storage = new FakeStorage();
        settings = new FakeSettings();
        service = new UploadService(repository, storage, settings);
    }

    @Test
    void acceptsOutOfOrderPartByPartNumber() {
        repository.file = file("UPLOADING");
        byte[] body = new byte[]{1, 2, 3, 4};

        service.putPart(7L, 2, 4, sha(body), body);

        assertEquals(body.length, storage.puts.get("task-files/uid-7/000002").length);
        UploadPart stored = repository.added.get(2);
        assertEquals(8L, stored.offset());
        assertEquals(4L, stored.size());
        assertEquals(sha(body), stored.sha256());
    }

    @Test
    void duplicatePartWithSameContentIsIdempotent() {
        repository.file = file("UPLOADING");
        byte[] body = new byte[]{1, 2, 3, 4};
        repository.existing.put(1, new UploadPart(1L, 1, 0L, 4L, sha(body),
                "task-files/uid-7/000001", null));

        service.putPart(7L, 1, 4, sha(body), body);

        assertTrue(storage.puts.isEmpty());
        assertTrue(repository.added.isEmpty());
    }

    @Test
    void completeRejectsMissingPart() {
        repository.file = file("UPLOADING");
        repository.parts = List.of(new UploadPart(1L, 2, 8L, 4L, "hash",
                "task-files/uid-7/000002", null));

        ApiException exception = assertThrows(ApiException.class, () -> service.complete(7L, null));

        assertEquals(400, exception.getStatus().value());
        assertTrue(exception.getMessage().contains("缺少第 1 块"));
    }

    @Test
    void completeValidatesPartsAndMarksReady() {
        repository.file = file("UPLOADING");
        repository.parts = List.of(
                new UploadPart(1L, 1, 0L, 8L, "hash-1", "task-files/uid-7/000001", null),
                new UploadPart(2L, 2, 8L, 4L, "hash-2", "task-files/uid-7/000002", null));

        FileCompleteRequest request = new FileCompleteRequest("a.bin", "uid-7", 7L,
                List.of(new FileCompletePart(1, "hash-1"), new FileCompletePart(2, "hash-2")));
        UploadView result = service.complete(7L, request);

        assertEquals("READY", result.status());
        assertEquals(12L, repository.completedSize);
    }

    @Test
    void completeIsIdempotentWhenAlreadyReady() {
        repository.file = file("READY");

        UploadView result = service.complete(7L, null);

        assertEquals("READY", result.status());
        assertFalse(repository.completed);
    }

    @Test
    void startViewUsesAmisCamelCaseProtocolKeys() throws Exception {
        String json = JsonSupport.mapper().writeValueAsString(new FileStartView("7", "uid-7", 8388608));

        assertTrue(json.contains("\"uploadId\":\"7\""));
        assertTrue(json.contains("\"chunkSize\":8388608"));
        assertFalse(json.contains("upload_id"));
    }

    private static UploadRecord file(String status) {
        return new UploadRecord(7L, "uid-7", "a.bin", 0L, "0644", false, 8,
                status, "task-files/uid-7/", null, "u-1", null, null);
    }

    private static UploadView view(String status) {
        return new UploadView(7L, "uid-7", "a.bin", 12L, "0644", false, 8, 2, 12L,
                status, null, "u-1", null, null, List.of());
    }

    private static String sha(byte[] body) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static class FakeUploadRepository extends UploadRepository {
        private UploadRecord file;
        private List<UploadPart> parts = List.of();
        private final Map<Integer, UploadPart> existing = new LinkedHashMap<>();
        private final Map<Integer, UploadPart> added = new LinkedHashMap<>();
        private boolean completed;
        private Long completedSize;

        FakeUploadRepository() {
            super(null);
        }

        @Override
        public UploadRecord find(long id) {
            return file;
        }

        @Override
        public UploadPart part(long fileId, int partNo) {
            return existing.get(partNo);
        }

        @Override
        public List<UploadPart> parts(long fileId) {
            return parts;
        }

        @Override
        public void addPart(long fileId, int partNo, long offset, long size, String sha256, String objectKey) {
            added.put(partNo, new UploadPart(partNo, partNo, offset, size, sha256, objectKey, null));
        }

        @Override
        public void complete(long fileId, long size) {
            completed = true;
            completedSize = size;
            file = new UploadRecord(file.id(), file.fileUid(), file.fileName(), size, file.mode(),
                    file.overwrite(), file.chunkSize(), "READY", file.objectPrefix(),
                    file.ownerTaskUid(), file.createBy(), file.createTime(), file.completeTime());
        }

        @Override
        public UploadView view(UploadRecord record) {
            return UploadServiceTest.view(record.status());
        }
    }

    private static class FakeStorage extends MinioFileStorageService {
        private final Map<String, byte[]> puts = new LinkedHashMap<>();

        FakeStorage() {
            super(null, null);
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public void put(String key, byte[] data) {
            puts.put(key, data);
        }
    }

    private static class FakeSettings extends SettingsService {
        FakeSettings() {
            super(null);
        }

        @Override
        public long maxFileBytes() {
            return 5L * 1024 * 1024 * 1024;
        }
    }
}
