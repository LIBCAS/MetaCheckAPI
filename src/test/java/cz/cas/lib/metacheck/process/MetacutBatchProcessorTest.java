package cz.cas.lib.metacheck.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metacut.MetacutOperator;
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

class MetacutBatchProcessorTest {

    @TempDir
    private Path tempDir;

    @Test
    void processesImagesInBatchFolderWhenProarcIsDisconnected() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metacut.baseUrl=http://metacut.example
                metacut.apiKey=test-key
                metacut.pollIntervalMs=1
                file.imageExtension=.full.jpg
                file.altoExtension=.xml
                file.ocrExtension=.txt
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Files.writeString(batchFolder.resolve("page_001.txt"), "ocr");

        Batch batch = batchManager.addNewBatch("batch", null);
        FakeMetacutOperator operator = new FakeMetacutOperator();

        new MetacutBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertEquals(1, operator.uploadedAlto);
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
        assertEquals("{\"ok\":true}", Files.readString(batchFolder.resolve("metakat.json")));
        assertTrue(batch.getLog().contains("Found 1 image(s), 1 ALTO file(s), 1 OCR text file(s)."));
        assertTrue(batch.getLog().contains(System.lineSeparator()));
    }

    @Test
    void processesConfiguredImportFolderAndCopiesResultToBatchFolder() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=true
                proarc.importFolder=import
                metacut.baseUrl=http://metacut.example
                metacut.apiKey=test-key
                metacut.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Path importFolder = Files.createDirectory(batchFolder.resolve("import"));
        Files.writeString(importFolder.resolve("page_001.full.jpg"), "image");
        Files.writeString(batchFolder.resolve("page_001.xml"), "<alto/>");
        Files.writeString(batchFolder.resolve("page_001.txt"), "ocr");

        Batch batch = batchManager.addNewBatch("batch", null);
        FakeMetacutOperator operator = new FakeMetacutOperator();

        new MetacutBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertEquals(1, operator.uploadedAlto);
        assertTrue(Files.exists(importFolder.resolve("metakat.json")));
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
        assertTrue(batch.getLog().contains("Found 1 image(s), 1 ALTO file(s), 1 OCR text file(s)."));
    }

    @Test
    void fallsBackToBatchFolderForImagesWhenImportFolderIsMissing() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=true
                proarc.importFolder=missing-import
                metacut.baseUrl=http://metacut.example
                metacut.apiKey=test-key
                metacut.pollIntervalMs=1
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path batchFolder = Files.createDirectory(config.getConfigHome().resolve("batch"));
        Files.writeString(batchFolder.resolve("page_001.full.jpg"), "image");

        Batch batch = batchManager.addNewBatch("batch", null);
        FakeMetacutOperator operator = new FakeMetacutOperator();

        new MetacutBatchProcessor(config, batchManager, (baseUrl, apiKey) -> operator).process(batch);

        assertEquals(1, operator.uploadedImages);
        assertTrue(Files.exists(batchFolder.resolve("metakat.json")));
    }

    @Test
    void rejectsBatchFolderOutsideAppHome() throws Exception {
        MetacheckConfiguration config = config("""
                proarc.connected=false
                metacut.baseUrl=http://metacut.example
                metacut.apiKey=test-key
                """);
        BatchManager batchManager = new BatchManager(initFactory());
        Path outsideFolder = Files.createDirectory(tempDir.resolve("outside"));

        Batch batch = batchManager.addNewBatch(outsideFolder.toString(), null);

        assertThrows(IOException.class,
                () -> new MetacutBatchProcessor(config, batchManager, (baseUrl, apiKey) -> new FakeMetacutOperator()).process(batch));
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

    private static final class FakeMetacutOperator extends MetacutOperator {
        private int uploadedImages;
        private int uploadedAlto;

        private FakeMetacutOperator() {
            super("http://metacut.example", "test-key");
        }

        @Override
        public JSONObject createJob(JSONArray images, boolean metaJsonRequired, boolean altoRequired) {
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
        public JSONObject getJob(String jobId) {
            return new JSONObject()
                    .put("id", jobId)
                    .put("state", STATE_DONE)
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
