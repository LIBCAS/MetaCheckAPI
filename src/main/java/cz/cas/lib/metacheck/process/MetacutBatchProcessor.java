package cz.cas.lib.metacheck.process;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metacut.MetacutOperator;
import cz.cas.lib.metacheck.server.rest.Utils;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

public class MetacutBatchProcessor implements BatchProcessor {

    private static final Logger LOG = LogManager.getLogger(MetacutBatchProcessor.class);
    private static final String RESULT_ZIP = "metacut-result.zip";
    private static final String RESULT_JSON = "metakat.json";

    private final MetacheckConfiguration config;
    private final BatchManager batchManager;
    private final BiFunction<String, String, MetacutOperator> operatorFactory;

    public MetacutBatchProcessor(MetacheckConfiguration config, BatchManager batchManager) {
        this(config, batchManager, MetacutOperator::new);
    }

    MetacutBatchProcessor(
            MetacheckConfiguration config,
            BatchManager batchManager,
            BiFunction<String, String, MetacutOperator> operatorFactory
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.batchManager = Objects.requireNonNull(batchManager, "batchManager must not be null");
        this.operatorFactory = Objects.requireNonNull(operatorFactory, "operatorFactory must not be null");
    }

    @Override
    public void process(Batch batch) throws Exception {
        BatchProcessor.pathRequired().process(batch);

        Path batchFolder = resolveBatchFolder(batch.getPath());
        if (!Files.isDirectory(batchFolder)) {
            throw new IOException("Batch folder does not exist: " + batchFolder);
        }

        Path imageFolder = resolveImageFolder(batchFolder);

        String imageExtension = config.getFileImageExtension();
        String altoExtension = config.getFileAltoExtension();
        String ocrExtension = config.getFileOcrExtension();

        List<Path> images = listFilesByExtension(imageFolder, imageExtension);
        List<Path> altoFiles = listFilesByExtension(batchFolder, altoExtension);
        List<Path> ocrFiles = listFilesByExtension(batchFolder, ocrExtension);

        if (images.isEmpty()) {
            throw new IOException("No image files with extension " + imageExtension + " found in " + imageFolder);
        }

        update(batch, "Found " + images.size() + " image(s), " + altoFiles.size()
                + " ALTO file(s), " + ocrFiles.size() + " OCR text file(s).");

        try (MetacutOperator metacut = operatorFactory.apply(config.getMetacutBaseUrl(), config.getMetacutApiKey())) {
            JSONArray jobImages = toJobImages(images);
            JSONObject job = metacut.createJob(jobImages, false, !altoFiles.isEmpty());
            String jobId = job.getString("id");

            update(batch, "MetaCut job created: " + jobId);
            update(batch, "Uploading images to MetaCut job " + jobId);
            uploadFiles(batch, metacut, jobId, images, batchFolder, imageExtension, altoExtension);
            update(batch, "Uploaded " + images.size() + " image(s) to MetaCut job " + jobId);

            update(batch, "Waiting for MetaCut job " + jobId + " to finish");
            waitUntilDone(batch, metacut, jobId);
            Path resultZip = imageFolder.resolve(RESULT_ZIP);
            update(batch, "Downloading MetaCut result for job " + jobId);
            try (InputStream result = metacut.downloadResultIfDone(jobId)) {
                Files.copy(result, resultZip, StandardCopyOption.REPLACE_EXISTING);
            }

            unzip(resultZip, imageFolder);
            copyResultJson(imageFolder, batchFolder);
            update(batch, "MetaCut result downloaded and copied to " + batchFolder.resolve(RESULT_JSON));
        }
    }

    private Path resolveBatchFolder(String batchPath) throws IOException {
        Path appHome = config.getConfigHome().toAbsolutePath().normalize();
        Path configuredPath = Paths.get(batchPath);
        Path batchFolder = configuredPath.isAbsolute()
                ? configuredPath.toAbsolutePath().normalize()
                : appHome.resolve(configuredPath).normalize();

        if (!batchFolder.startsWith(appHome)) {
            throw new IOException("Batch folder must be inside appHome: " + batchPath);
        }
        return Utils.resolveFolderLink(batchFolder);
    }

    private Path resolveImageFolder(Path batchFolder) throws IOException {
        if (!config.isProarcConnected()) {
            LOG.info("ProArc is not connected, processing directly in batch folder: {}", batchFolder);
            return batchFolder;
        }

        Path configured = Paths.get(config.getProarcImportFolder());
        Path importFolder = configured.isAbsolute()
                ? configured.toAbsolutePath().normalize()
                : batchFolder.resolve(configured).normalize();
        importFolder = Utils.resolveFolderLink(importFolder);
        if (!Files.isDirectory(importFolder)) {
            LOG.info("ProArc import folder not found, processing images directly in batch folder: {}", importFolder);
            return batchFolder;
        }
        LOG.info("Processing images from ProArc import folder: {}", importFolder);
        return importFolder;
    }

    private void uploadFiles(
            Batch batch,
            MetacutOperator metacut,
            String jobId,
            List<Path> images,
            Path altoFolder,
            String imageExtension,
            String altoExtension
    ) throws IOException {
        for (int i = 0; i < images.size(); i++) {
            Path image = images.get(i);
            String imageName = image.getFileName().toString();
            metacut.uploadImage(jobId, imageName, image);

            Optional<Path> alto = siblingWithExtension(image, altoFolder, imageExtension, altoExtension);
            if (alto.isPresent()) {
                metacut.uploadAltoXml(jobId, imageName, alto.get());
            }

            LOG.info("Uploaded {}/{} image(s) to MetaCut job {}", i + 1, images.size(), jobId);
        }
    }

    private void waitUntilDone(Batch batch, MetacutOperator metacut, String jobId) throws IOException, InterruptedException {
        long interval = config.getMetacutPollIntervalMs();
        long timeout = config.getMetacutPollTimeoutMs();
        long deadline = System.currentTimeMillis() + timeout;

        while (true) {
            JSONObject job = metacut.getJob(jobId);
            String state = job.getString("state");
            double progress = job.optDouble("progress", 0.0);
            LOG.info("MetaCut job {} state={}, progress={}", jobId, state, progress);

            if (MetacutOperator.STATE_DONE.equals(state)) {
                return;
            }
            if ("error".equals(state) || "cancelled".equals(state) || "failed".equals(state)) {
                throw new IOException("MetaCut job " + jobId + " ended with state: " + state);
            }
            if (System.currentTimeMillis() >= deadline) {
                throw new IOException("Timed out waiting for MetaCut job " + jobId);
            }

            Thread.sleep(Math.max(1000, interval));
        }
    }

    private void unzip(Path zip, Path targetFolder) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                Path target = targetFolder.resolve(entry.getName()).normalize();
                if (!target.startsWith(targetFolder)) {
                    throw new IOException("ZIP entry escapes target folder: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                in.closeEntry();
            }
        }
    }

    private void copyResultJson(Path importFolder, Path batchFolder) throws IOException {
        Path result = importFolder.resolve(RESULT_JSON);
        if (!Files.isRegularFile(result)) {
            try (Stream<Path> files = Files.walk(importFolder)) {
                result = files
                        .filter(Files::isRegularFile)
                        .filter(path -> RESULT_JSON.equalsIgnoreCase(path.getFileName().toString()))
                        .findFirst()
                        .orElseThrow(() -> new IOException("Result JSON not found in " + importFolder));
            }
        }
        Files.copy(result, batchFolder.resolve(RESULT_JSON), StandardCopyOption.REPLACE_EXISTING);
    }

    private JSONArray toJobImages(List<Path> images) {
        JSONArray result = new JSONArray();
        for (int i = 0; i < images.size(); i++) {
            result.put(MetacutOperator.image(images.get(i).getFileName().toString(), i));
        }
        return result;
    }

    private List<Path> listFilesByExtension(Path folder, String extension) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> hasExtension(path, extension))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                    .collect(Collectors.toList());
        }
    }

    private Optional<Path> siblingWithExtension(Path image, Path targetFolder, String sourceExtension, String targetExtension) {
        String filename = image.getFileName().toString();
        String lowerFilename = filename.toLowerCase(Locale.ROOT);
        String basename = lowerFilename.endsWith(sourceExtension)
                ? filename.substring(0, filename.length() - sourceExtension.length())
                : filename;
        Path sibling = targetFolder.resolve(basename + targetExtension);
        return Files.isRegularFile(sibling) ? Optional.of(sibling) : Optional.empty();
    }

    private boolean hasExtension(Path path, String extension) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension);
    }

    private void update(Batch batch, String message) {
        LOG.info("Batch id={} - {}", batch.getId(), message);
        batchManager.updateRunningLog(batch, message);
    }
}
