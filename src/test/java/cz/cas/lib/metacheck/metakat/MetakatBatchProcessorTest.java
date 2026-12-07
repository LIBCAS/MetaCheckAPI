package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.process.Process;
import cz.cas.lib.metacheck.server.rest.dto.ElementInfoType;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.h2.jdbcx.JdbcDataSource;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MetakatBatchProcessorTest {

    @TempDir
    private Path tempDir;

    @Test
    void preservesProvenanceAndReadsSummariesFromSampleArchive() throws Exception {
        MetacheckConfiguration config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();
        operator.resultFiles = new LinkedHashMap<>();
        try (InputStream resource = getClass().getResourceAsStream("e6b80357-c265-42fb-9080-88f64098682f.zip");
                ZipInputStream zip = new ZipInputStream(resource)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    operator.resultFiles.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }

        new MetakatBatchProcessor(config, batchManager, (url, key) -> operator).process(batch);

        JSONObject result = new JSONObject(Files.readString(batchFolder.resolve("metakat.json")));
        JSONArray elements = result.getJSONArray("elements");
        assertEquals(25, elements.length());
        int provenanceCount = 0;
        for (int i = 0; i < elements.length(); i++) {
            JSONObject element = elements.getJSONObject(i);
            String mods = element.getString("mods");
            ModsValidator.validate(mods);
            assertEquals(operator.resultFiles.get("mods/" + element.getString("id") + ".xml"), mods);
            assertEquals(mods, new MetakatJsonParser(config).getMetadata(result, element.getString("id")).mods);
            if (mods.contains("<mods:extension type=\"metakatProvenance\">")) {
                provenanceCount++;
            }
            element.put("pageType", new JSONArray().put("ignored").put(0.001));
            element.put("editedByMetacheck", new JSONObject().put("pageType", "ignored"));
        }
        assertEquals(24, provenanceCount);
        var objects = new MetakatJsonParser(config).extractObjects(result);
        assertEquals(25, objects.size());
        for (var object : objects) {
            if ("page".equals(object.model)) {
                assertEquals(6, object.elementsInfoResponse.size());
                assertTrue(object.elementsInfoResponse.stream().anyMatch(field ->
                        field.field == ElementInfoType.pageType
                                && field.value != null));
            } else {
                assertEquals(1, object.elementsInfoResponse.size());
                assertNull(object.percentage);
            }
        }
        var cover = objects.stream().filter(object ->
                "01751c86-e62c-4f87-b4fe-1ccfa7bc4536".equals(object.uuid)).findFirst().orElseThrow();
        // Both samples lack configured page fields (including side), so their summaries are incomplete.
        assertNull(cover.percentage);
        var page = objects.stream().filter(object ->
                "58ffe866-d3c3-49bf-85a4-9cd786ea6759".equals(object.uuid)).findFirst().orElseThrow();
        assertNull(page.percentage);
        assertEquals(0.998, ModsObjectMetadata.extract(
                new MetakatJsonParser(config).getMetadata(result, cover.uuid).mods, "page",
                java.util.List.of("pageType")).percentage());
        assertEquals(0.49937868118286133, ModsObjectMetadata.extract(
                new MetakatJsonParser(config).getMetadata(result, page.uuid).mods, "page",
                java.util.List.of("pageNumber")).percentage());
        assertTrue(cover.elementsInfoResponse.stream().anyMatch(field ->
                field.field == ElementInfoType.pageType
                        && "frontCover".equals(field.value)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void embedsModsByElementIdInDownloadedJson(boolean separateImportFolder) throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=%s
                proarc.importFolder=import
                metakat.apiKey=test-key
                """.formatted(separateImportFolder));
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Path imageFolder = separateImportFolder
                ? Files.createDirectory(batchFolder.resolve("import")) : batchFolder;
        Files.writeString(imageFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();
        String volumeMods = """
                <?xml version="1.0" encoding="UTF-8"?>
                <mods:mods xmlns:mods="http://www.loc.gov/mods/v3">
                  <mods:titleInfo><mods:title>Příliš &amp; žluťoučký</mods:title></mods:titleInfo>
                </mods:mods>
                """;
        String pageMods = "<mods xmlns=\"http://www.loc.gov/mods/v3\"/>";
        operator.resultFiles = new LinkedHashMap<>();
        // A wrapper folder is supported; ZIP entry order need not match element order.
        operator.resultFiles.put("result/mods/page-id.xml", pageMods);
        operator.resultFiles.put("result/metakat.json", """
                {"elements":[
                  {"id":"volume-id","type":"volume","title":["Příliš",0.95]},
                  {"id":"page-id","type":"page"},
                  {"id":"without-mods","type":"page"}
                ],"page_to_image_mapping":{"page-id":"page_001.full.jpg"}}
                """);
        operator.resultFiles.put("result/mods/volume-id.xml", volumeMods);

        new MetakatBatchProcessor(config, batchManager, (url, key) -> operator).process(batch);

        JSONObject result = new JSONObject(Files.readString(batchFolder.resolve("metakat.json")));
        JSONArray elements = result.getJSONArray("elements");
        assertEquals(volumeMods, elements.getJSONObject(0).getString("mods"));
        assertEquals(pageMods, elements.getJSONObject(1).getString("mods"));
        assertFalse(elements.getJSONObject(2).has("mods"));
        assertEquals(0.95, elements.getJSONObject(0).getJSONArray("title").getDouble(1));
        assertEquals("page_001.full.jpg", result.getJSONObject("page_to_image_mapping").getString("page-id"));
        assertEquals(volumeMods, Files.readString(batchFolder.resolve(".metacheck-" + batch.getId())
                .resolve("extracted/result/mods/volume-id.xml")));
        assertTrue(Files.exists(batchFolder.resolve(".metacheck-" + batch.getId()).resolve("metakat-result.zip")));
    }

    @Test
    void processesImagesInBatchFolderWhenProarcIsDisconnected() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                file.imageExtension=.full.jpg
                file.altoExtension=.xml
                file.ocrExtension=.txt
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Files.writeString(batchFolder.resolve("page_001.txt"), "ocr");

        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();

        new MetakatBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertEquals(1, operator.uploadedAlto);
        assertTrue(operator.altoRequired);
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
        assertEquals("{\"ok\":true}", Files.readString(batchFolder.resolve("metakat.json")));
        assertTrue(batch.getLog().contains("Found 1 image(s), 1 ALTO file(s)."));
        assertTrue(batch.getLog().contains(System.lineSeparator()));
    }

    @Test
    void processesConfiguredImportFolderAndCopiesResultToBatchFolder() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=true
                proarc.importFolder=import
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Path importFolder = Files.createDirectory(batchFolder.resolve("import"));
        Files.writeString(importFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Files.writeString(batchFolder.resolve("page_001.txt"), "ocr");
        Files.writeString(importFolder.resolve("packageInfo.json"), "{\"type\":\"monograph\"}");

        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();

        new MetakatBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertEquals(1, operator.uploadedAlto);
        assertEquals(1, operator.uploadedProarcJson);
        assertTrue(operator.metaJsonRequired);
        assertEquals("{\"type\":\"monograph\"}", operator.uploadedProarcJsonText);
        assertTrue(Files.exists(batchFolder.resolve(".metacheck-" + batch.getId()).resolve("extracted/metakat.json")));
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
        assertTrue(batch.getLog().contains("Found 1 image(s), 1 ALTO file(s)."));
        assertTrue(batch.getLog().contains("Uploaded packageInfo.json to MetaKat job job-1"));
    }

    @Test
    void fallsBackToBatchFolderForImagesWhenImportFolderIsMissing() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=true
                proarc.importFolder=missing-import
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");

        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();

        new MetakatBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
    }

    @Test
    void uploadsPackageInfoFromBatchFolderWhenImportFolderDoesNotContainIt() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=true
                proarc.importFolder=import
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Path importFolder = Files.createDirectory(batchFolder.resolve("import"));
        Files.writeString(importFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Files.writeString(batchFolder.resolve("packageInfo.json"), "{\"from\":\"batch\"}");

        Batch batch = batchManager.addNewBatch("batch",  null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();

        new MetakatBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedProarcJson);
        assertTrue(operator.metaJsonRequired);
        assertEquals("{\"from\":\"batch\"}", operator.uploadedProarcJsonText);
    }

    @Test
    void rejectsBatchFolderOutsideAppHome() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path outsideFolder = Files.createDirectory(tempDir.resolve("outside"));

        Batch batch = batchManager.addNewBatch(outsideFolder.toString(), null, "monograph");

        assertThrows(IOException.class,
                () -> new MetakatBatchProcessor(config, batchManager, (baseUrl, apiKey) -> new FakeMetakatOperator()).process(batch));
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancelled", "failed"})
    void terminalMetakatErrorStateMarksBatchAsFailed(String metakatState) throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metakat.baseUrl=http://metakat.example
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");

        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator(metakatState);
        MetakatBatchProcessor processor = new MetakatBatchProcessor(
                config,
                batchManager,
                (baseUrl, apiKey) -> operator
        );

        Batch result = new Process(batch, batchManager, processor).start();

        assertEquals(Batch.State.FAILED, result.getState());
        assertEquals(Batch.State.FAILED, batchManager.findBatch(batch.getId()).getState());
        assertTrue(result.getLog().contains("MetaKat job job-1 ended with state: " + metakatState));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsMissingAltoBeforeCreatingJob(boolean partialAlto) throws Exception {
        MetacheckConfiguration config = config("proarc.connected=false");
        BatchManager batchManager = new BatchManager(initFactory());
        Path folder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(folder.resolve("page_001.full.jpg"), "image");
        Files.writeString(folder.resolve("page_002.full.jpg"), "image");
        if (partialAlto) {
            Files.writeString(folder.resolve("page_001.xml"), "<alto/>");
        }
        // An unrelated XML must not count as ALTO for either image.
        Files.writeString(folder.resolve("unrelated.xml"), "<alto/>");
        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator();

        IOException error = assertThrows(IOException.class,
                () -> new MetakatBatchProcessor(config, batchManager, (url, key) -> operator).process(batch));

        assertTrue(error.getMessage().contains(partialAlto ? "page_002.full.jpg" : "page_001.full.jpg"));
        assertEquals(0, operator.createdJobs);
        assertEquals(0, operator.uploadedImages);
        operator.close();
    }

    @Test
    void waitsForRetryAfterError() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                metakat.pollTimeoutMs=10000
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path folder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(folder.resolve("page_001.full.jpg"), "image");
        Files.writeString(folder.resolve("page_001.xml"), "<alto/>");
        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator("error", "queued", "processing", "done");

        new MetakatBatchProcessor(config, batchManager, (url, key) -> operator).process(batch);

        assertEquals(4, operator.polls);
        assertTrue(Files.exists(folder.resolve("metakat.json")));
    }

    @Test
    void timesOutIfErrorIsNeverRetried() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metakat.apiKey=test-key
                metakat.pollIntervalMs=1
                metakat.pollTimeoutMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path folder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(folder.resolve("page_001.full.jpg"), "image");
        Files.writeString(folder.resolve("page_001.xml"), "<alto/>");
        Batch batch = batchManager.addNewBatch("batch", null, "monograph");
        FakeMetakatOperator operator = new FakeMetakatOperator("error");

        IOException error = assertThrows(IOException.class,
                () -> new MetakatBatchProcessor(config, batchManager, (url, key) -> operator).process(batch));

        assertTrue(error.getMessage().contains("Timed out waiting for MetaKat job job-1"));
    }

    private MetacheckConfiguration config(String properties) throws Exception {
        Path configHome = Files.createDirectory(tempDir.resolve("config-" + UUID.randomUUID()));
        Files.writeString(configHome.resolve(MetacheckConfiguration.CONFIG_FILE_NAME), properties);
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, configHome.toString()
        ));
    }

    @Test
    void retryAfterUploadFailureUploadsEveryFileToANewJob() throws Exception {
        var config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
        var manager = new BatchManager(initFactory());
        Batch batch = retryBatch(config, manager);
        var operator = new FakeMetakatOperator();
        operator.failUpload = true;
        var processor = new MetakatBatchProcessor(config, manager, (url, key) -> operator);
        assertEquals(Batch.State.FAILED, new Process(batch, manager, processor).start().getState());
        assertEquals(Batch.ProcessingStep.UPLOADING, manager.findBatch(batch.getId()).getProcessingStep());
        Batch result = new Process(manager.restartBatch(batch.getId()), manager, processor).start();
        assertEquals(Batch.State.GENERATED, result.getState());
        assertEquals(Batch.ProcessingStep.COMPLETED, result.getProcessingStep());
        assertEquals(2, operator.createdJobs);
        assertEquals(3, operator.uploadedImages);
        assertEquals(3, operator.uploadedAlto);
        assertEquals(2, operator.uploadedProarcJson);
    }

    @Test
    void retryAfterPollingOrDownloadFailureReusesTheExistingJobAndSkipsInputs() throws Exception {
        for (boolean polling : new boolean[]{true, false}) {
            var config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
            var manager = new BatchManager(initFactory());
            Batch batch = retryBatch(config, manager);
            var operator = new FakeMetakatOperator();
            operator.failPoll = polling;
            operator.failDownload = !polling;
            var processor = new MetakatBatchProcessor(config, manager, (url, key) -> operator);
            assertEquals(Batch.State.FAILED, new Process(batch, manager, processor).start().getState());
            Batch failed = manager.findBatch(batch.getId());
            assertEquals(polling ? Batch.ProcessingStep.WAITING : Batch.ProcessingStep.DOWNLOADING, failed.getProcessingStep());
            assertEquals("job-1", failed.getMetakatJobId());
            // Download/poll retries must not require the original input files to remain available.
            Files.delete(config.getConfigHome().resolve("retry/page_001.xml"));
            Files.delete(config.getConfigHome().resolve("retry/page_002.full.jpg"));
            assertEquals(Batch.State.GENERATED,
                    new Process(manager.restartBatch(batch.getId()), manager, processor).start().getState());
            assertEquals(1, operator.createdJobs);
            assertEquals(2, operator.uploadedImages);
            assertEquals(2, operator.uploadedAlto);
            assertEquals(1, operator.uploadedProarcJson);
            assertEquals("job-1", operator.lastDownloadedJob);
        }
    }

    @Test
    void retryLocalImportUsesCompletedArchiveWithoutDownloadingAgain() throws Exception {
        var config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
        var manager = new BatchManager(initFactory());
        Batch batch = retryBatch(config, manager);
        Path blocked = Files.createDirectory(config.getConfigHome().resolve("retry/metakat.json"));
        Files.writeString(blocked.resolve("blocker"), "blocked");
        var operator = new FakeMetakatOperator();
        var processor = new MetakatBatchProcessor(config, manager, (url, key) -> operator);
        assertEquals(Batch.State.FAILED, new Process(batch, manager, processor).start().getState());
        assertEquals(Batch.ProcessingStep.IMPORTING, manager.findBatch(batch.getId()).getProcessingStep());
        Files.delete(blocked.resolve("blocker"));
        Files.delete(blocked);
        var localOnly = new MetakatBatchProcessor(config, manager, (url, key) -> {
            throw new AssertionError("Local import must not contact Metakat.");
        });
        assertEquals(Batch.State.GENERATED,
                new Process(manager.restartBatch(batch.getId()), manager, localOnly).start().getState());
        assertEquals(1, operator.downloads);
        assertEquals(1, operator.createdJobs);
    }

    @Test
    void terminalMetakatFailureRetriesWithFreshUpload() throws Exception {
        var config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
        var manager = new BatchManager(initFactory());
        Batch batch = retryBatch(config, manager);
        var failed = new FakeMetakatOperator("failed");
        assertEquals(Batch.State.FAILED, new Process(batch, manager,
                new MetakatBatchProcessor(config, manager, (url, key) -> failed)).start().getState());
        assertEquals(Batch.ProcessingStep.UPLOADING, manager.findBatch(batch.getId()).getProcessingStep());
        var next = new FakeMetakatOperator();
        assertEquals(Batch.State.GENERATED, new Process(manager.restartBatch(batch.getId()), manager,
                new MetakatBatchProcessor(config, manager, (url, key) -> next)).start().getState());
        assertEquals(1, next.createdJobs);
        assertEquals(2, next.uploadedImages);
    }

    private Batch retryBatch(MetacheckConfiguration config, BatchManager manager) throws Exception {
        Path folder = Files.createDirectories(config.getConfigHome().resolve("retry"));
        for (String page : java.util.List.of("page_001", "page_002")) {
            Files.writeString(folder.resolve(page + ".full.jpg"), "image");
            Files.writeString(folder.resolve(page + ".xml"), "<alto/>");
        }
        Files.writeString(folder.resolve("packageInfo.json"), "{}");
        return manager.addNewBatch("retry", null, "monograph");
    }

    @Test
    void missingOrInvalidResultRetriesDownloadWithoutRepeatingUpload() throws Exception {
        for (boolean invalid : new boolean[]{true, false}) {
            var config = config("proarc.connected=false\nmetakat.apiKey=test-key\n");
            var manager = new BatchManager(initFactory());
            Batch batch = retryBatch(config, manager);
            var operator = new FakeMetakatOperator();
            operator.invalidResult = invalid;
            operator.missingResult = !invalid;
            var processor = new MetakatBatchProcessor(config, manager, (url, key) -> operator);
            assertEquals(Batch.State.FAILED, new Process(batch, manager, processor).start().getState());
            assertEquals(Batch.ProcessingStep.DOWNLOADING, manager.findBatch(batch.getId()).getProcessingStep());
            assertFalse(Files.exists(config.getConfigHome().resolve("retry/.metacheck-" + batch.getId())
                    .resolve(MetakatJsonParser.RESULT_ZIP)));
            assertEquals(Batch.State.GENERATED,
                    new Process(manager.restartBatch(batch.getId()), manager, processor).start().getState());
            assertEquals(2, operator.downloads);
            assertEquals(1, operator.createdJobs);
            assertEquals(2, operator.uploadedImages);
        }
    }

    private static EmpireDaoFactory initFactory() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        EmpireDaoFactory factory = new EmpireDaoFactory(EmpireConfiguration.postgres(dataSource));
        factory.init();
        return factory;
    }

    private static final class FakeMetakatOperator extends MetakatOperator {
        private int createdJobs;
        private int polls;
        private int uploadedImages;
        private int uploadedAlto;
        private int uploadedProarcJson;
        private int downloads;
        private boolean failUpload;
        private boolean failPoll;
        private boolean failDownload;
        private boolean invalidResult;
        private boolean missingResult;
        private String lastDownloadedJob;
        private boolean metaJsonRequired;
        private boolean altoRequired;
        private String uploadedProarcJsonText;
        private final String[] jobStates;
        private Map<String, String> resultFiles = Map.of("metakat.json", "{\"ok\":true}");

        private FakeMetakatOperator() {
            this(STATE_DONE);
        }

        private FakeMetakatOperator(String... jobStates) {
            super("http://metakat.example", "test-key");
            this.jobStates = jobStates;
        }

        @Override
        public JSONObject createJob(JSONArray images, boolean metaJsonRequired, String engine, boolean altoRequired) {
            createdJobs++;
            this.metaJsonRequired = metaJsonRequired;
            this.altoRequired = altoRequired;
            return new JSONObject().put("id", "job-1");
        }

        @Override
        public JSONObject uploadImage(String jobId, String imageName, Path imagePath) {
            uploadedImages++;
            return new JSONObject();
        }

        @Override
        public JSONObject uploadAltoXml(String jobId, String imageName, Path altoXmlPath) throws IOException {
            uploadedAlto++;
            if (failUpload) { failUpload = false; throw new IOException("Upload failed"); }
            return new JSONObject();
        }

        @Override
        public JSONObject uploadProarcJson(String jobId, Path proarcJsonPath) throws IOException {
            uploadedProarcJson++;
            uploadedProarcJsonText = Files.readString(proarcJsonPath);
            return new JSONObject();
        }

        @Override
        public JSONObject getJob(String jobId) throws IOException {
            if (failPoll) { failPoll = false; throw new IOException("Polling failed"); }
            return new JSONObject()
                    .put("id", jobId)
                    .put("state", jobStates[Math.min(polls++, jobStates.length - 1)])
                    .put("progress", 1.0);
        }

        @Override
        public InputStream downloadResultIfDone(String jobId) throws IOException {
            downloads++;
            lastDownloadedJob = jobId;
            if (failDownload) { failDownload = false; throw new IOException("Download failed"); }
            if (invalidResult) {
                invalidResult = false;
                return new ByteArrayInputStream("invalid ZIP".getBytes(StandardCharsets.UTF_8));
            }
            if (missingResult) { missingResult = false; return null; }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, String> file : resultFiles.entrySet()) {
                    zip.putNextEntry(new ZipEntry(file.getKey()));
                    zip.write(file.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
            }
            return new ByteArrayInputStream(bytes.toByteArray());
        }
    }
}
