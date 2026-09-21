package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.process.Process;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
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
        assertTrue(Files.exists(importFolder.resolve("metakat.json")));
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
    @ValueSource(strings = {"error", "cancelled", "failed"})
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

    private MetacheckConfiguration config(String properties) throws Exception {
        Path configHome = Files.createDirectory(tempDir.resolve("config-" + UUID.randomUUID()));
        Files.writeString(configHome.resolve(MetacheckConfiguration.CONFIG_FILE_NAME), properties);
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, configHome.toString()
        ));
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
        private int uploadedImages;
        private int uploadedAlto;
        private int uploadedProarcJson;
        private boolean metaJsonRequired;
        private String uploadedProarcJsonText;
        private final String jobState;

        private FakeMetakatOperator() {
            this(STATE_DONE);
        }

        private FakeMetakatOperator(String jobState) {
            super("http://metakat.example", "test-key");
            this.jobState = jobState;
        }

        @Override
        public JSONObject createJob(JSONArray images, boolean metaJsonRequired, String engine, boolean altoRequired) {
            this.metaJsonRequired = metaJsonRequired;
            return new JSONObject().put("id", "job-1");
        }

        @Override
        public JSONObject uploadImage(String jobId, String imageName, Path imagePath) {
            uploadedImages++;
            return new JSONObject();
        }

        @Override
        public JSONObject uploadAltoXml(String jobId, String imageName, Path altoXmlPath) {
            uploadedAlto++;
            return new JSONObject();
        }

        @Override
        public JSONObject uploadProarcJson(String jobId, Path proarcJsonPath) throws IOException {
            uploadedProarcJson++;
            uploadedProarcJsonText = Files.readString(proarcJsonPath);
            return new JSONObject();
        }

        @Override
        public JSONObject getJob(String jobId) {
            return new JSONObject()
                    .put("id", jobId)
                    .put("state", jobState)
                    .put("progress", 1.0);
        }

        @Override
        public InputStream downloadResultIfDone(String jobId) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("metakat.json"));
                zip.write("{\"ok\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            return new ByteArrayInputStream(bytes.toByteArray());
        }
    }
}
