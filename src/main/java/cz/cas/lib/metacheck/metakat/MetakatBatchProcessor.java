package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.process.BatchStoppedException;
import cz.cas.lib.metacheck.process.BatchProcessor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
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
import java.util.zip.ZipFile;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import static cz.cas.lib.metacheck.metakat.MetakatJsonParser.RESULT_JSON;
import static cz.cas.lib.metacheck.utils.Utils.resolveFolderPath;
import static cz.cas.lib.metacheck.utils.Utils.resolveImageFolderPath;

public class MetakatBatchProcessor implements BatchProcessor {

    private static final Logger LOG = LogManager.getLogger(MetakatBatchProcessor.class);
    private static final String PACKAGE_INFO_JSON = "packageInfo.json";

    private final MetacheckConfiguration config;
    private final BatchManager batchManager;
    private final BiFunction<String, String, MetakatOperator> operatorFactory;

    public MetakatBatchProcessor(MetacheckConfiguration config, BatchManager batchManager) {
        this(config, batchManager, MetakatOperator::new);
    }

    MetakatBatchProcessor(
            MetacheckConfiguration config,
            BatchManager batchManager,
            BiFunction<String, String, MetakatOperator> operatorFactory
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.batchManager = Objects.requireNonNull(batchManager, "batchManager must not be null");
        this.operatorFactory = Objects.requireNonNull(operatorFactory, "operatorFactory must not be null");
    }

    @Override
    public void process(Batch batch) throws Exception {
        BatchProcessor.pathRequired().process(batch);

        Path batchFolder = resolveFolderPath(config, batch.getPath());
        if (!Files.isDirectory(batchFolder)) {
            throw new IOException("Batch folder does not exist: " + batchFolder);
        }

        Path workFolder = batchFolder.resolve(".metacheck-" + batch.getId());
        Path resultZip = workFolder.resolve(MetakatJsonParser.RESULT_ZIP);
        if (batch.getProcessingStep() == Batch.ProcessingStep.COMPLETED) {
            return;
        }
        if (batch.getProcessingStep() == Batch.ProcessingStep.IMPORTING && !Files.isRegularFile(resultZip)) {
            batchManager.checkpoint(batch, Batch.ProcessingStep.DOWNLOADING, batch.getMetakatJobId());
        }
        stopIfRequested(batch);
        if (batch.getProcessingStep() == Batch.ProcessingStep.IMPORTING) {
            importResult(batch, workFolder, batchFolder);
            return;
        }
        boolean uploadRequired = batch.getMetakatJobId() == null || batch.getMetakatJobId().isBlank()
                || batch.getProcessingStep() == null || batch.getProcessingStep() == Batch.ProcessingStep.PREPARING
                || batch.getProcessingStep() == Batch.ProcessingStep.UPLOADING;
        List<Path> images = List.of();
        Optional<Path> packageInfo = Optional.empty();
        String imageExtension = config.getFileImageExtension();
        String altoExtension = config.getFileAltoExtension();
        if (uploadRequired) {
            Path imageFolder = resolveImageFolderPath(config, batchFolder);
            batchManager.checkpoint(batch, Batch.ProcessingStep.PREPARING, null);
            images = listFilesByExtension(imageFolder, imageExtension);
            packageInfo = findPackageInfo(batchFolder, imageFolder);
            if (images.isEmpty()) {
                throw new IOException("No image files with extension " + imageExtension + " found in " + imageFolder);
            }
            for (Path image : images) {
                requireAlto(image, batchFolder, imageExtension, altoExtension);
            }
            update(batch, "Found " + images.size() + " image(s), "
                    + listFilesByExtension(batchFolder, altoExtension).size() + " ALTO file(s).");
        }
        try (MetakatOperator metakat = operatorFactory.apply(config.getMetakatBaseUrl(), config.getMetakatApiKey())) {
            if (uploadRequired) {
                batchManager.checkpoint(batch, Batch.ProcessingStep.UPLOADING, null);
                JSONObject job = metakat.createJob(toJobImages(images), packageInfo.isPresent(), batch.getEngine(), true);
                String jobId = job.getString("id");
                batchManager.checkpoint(batch, Batch.ProcessingStep.UPLOADING, jobId);
                update(batch, "MetaKat job created: " + jobId);
                if (packageInfo.isPresent()) {
                    update(batch, "Uploading " + PACKAGE_INFO_JSON + " to MetaKat job " + jobId);
                    metakat.uploadProarcJson(jobId, packageInfo.get());
                    update(batch, "Uploaded " + PACKAGE_INFO_JSON + " to MetaKat job " + jobId);
                }
                update(batch, "Uploading images to MetaKat job " + jobId);
                uploadFiles(batch, metakat, jobId, images, batchFolder, imageExtension, altoExtension);
                stopIfRequested(batch);
                batchManager.checkpoint(batch, Batch.ProcessingStep.WAITING, jobId);
                update(batch, "Uploaded " + images.size() + " image(s) to MetaKat job " + jobId);
            }
            String jobId = batch.getMetakatJobId();
            if (batch.getProcessingStep() == Batch.ProcessingStep.WAITING) {
                update(batch, "Waiting for MetaKat job " + jobId + " to finish");
                waitUntilDone(batch, metakat, jobId);
                batchManager.checkpoint(batch, Batch.ProcessingStep.DOWNLOADING, jobId);
            }
            if (batch.getProcessingStep() == Batch.ProcessingStep.DOWNLOADING) {
                stopIfRequested(batch);
                update(batch, "Downloading MetaKat result for job " + jobId);
                Files.createDirectories(workFolder);
                Path partial = workFolder.resolve(MetakatJsonParser.RESULT_ZIP + ".part");
                try (InputStream result = metakat.downloadResultIfDone(jobId)) {
                    if (result == null) {
                        throw new IOException("MetaKat result is not available for job " + jobId);
                    }
                    Files.copy(result, partial, StandardCopyOption.REPLACE_EXISTING);
                }
                // Verify the complete download before making it reusable after a restart.
                try (ZipFile zip = new ZipFile(partial.toFile())) {
                    if (zip.stream().noneMatch(entry -> !entry.isDirectory()
                            && (entry.getName().equals(RESULT_JSON) || entry.getName().endsWith("/" + RESULT_JSON)))) {
                        throw new IOException("MetaKat result ZIP does not contain " + RESULT_JSON);
                    }
                }
                try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(partial))) {
                    while (zip.getNextEntry() != null) {
                        stopIfRequested(batch);
                        zip.transferTo(java.io.OutputStream.nullOutputStream());
                        zip.closeEntry();
                    }
                }
                moveResult(partial, resultZip);
                batchManager.checkpoint(batch, Batch.ProcessingStep.IMPORTING, jobId);
            }
            importResult(batch, workFolder, batchFolder);
        }
    }

    private void importResult(Batch batch, Path workFolder, Path batchFolder) throws IOException {
        stopIfRequested(batch);
        Path extracted = workFolder.resolve("extracted");
        Files.createDirectories(extracted);
        unzip(workFolder.resolve(MetakatJsonParser.RESULT_ZIP), extracted);
        copyResultJson(extracted, batchFolder);
        batchManager.checkpoint(batch, Batch.ProcessingStep.COMPLETED, batch.getMetakatJobId());
        update(batch, "MetaKat result downloaded and copied to " + batchFolder.resolve(RESULT_JSON));
    }

    private static void moveResult(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Optional<Path> findPackageInfo(Path batchFolder, Path imageFolder) {
        Path packageInfo = imageFolder.resolve(PACKAGE_INFO_JSON);
        if (Files.isRegularFile(packageInfo)) {
            return Optional.of(packageInfo);
        }
        if (!batchFolder.equals(imageFolder)) {
            packageInfo = batchFolder.resolve(PACKAGE_INFO_JSON);
            if (Files.isRegularFile(packageInfo)) {
                return Optional.of(packageInfo);
            }
        }
        return Optional.empty();
    }

    private void uploadFiles(
            Batch batch,
            MetakatOperator metakat,
            String jobId,
            List<Path> images,
            Path altoFolder,
            String imageExtension,
            String altoExtension
    ) throws IOException {
        for (int i = 0; i < images.size(); i++) {
            stopIfRequested(batch);
            Path image = images.get(i);
            String imageName = image.getFileName().toString();
            metakat.uploadImage(jobId, imageName, image);

            Path alto = requireAlto(image, altoFolder, imageExtension, altoExtension);
            metakat.uploadAltoXml(jobId, imageName, alto);

            LOG.info("Uploaded {}/{} image(s) to MetaKat job {}", i + 1, images.size(), jobId);
        }
    }

    private void waitUntilDone(Batch batch, MetakatOperator metakat, String jobId) throws IOException, InterruptedException {
        long interval = config.getMetakatPollIntervalMs();
        long timeout = config.getMetakatPollTimeoutMs();
        long deadline = System.currentTimeMillis() + timeout;

        while (true) {
            stopIfRequested(batch);
            JSONObject job = metakat.getJob(jobId);
            String state = job.getString("state");
            double progress = job.optDouble("progress", 0.0);
            LOG.info("MetaKat job {} state={}, progress={}", jobId, state, progress);

            if (MetakatOperator.STATE_DONE.equals(state)) {
                return;
            }
            // An error can be retried by MetaKat; only failed and cancelled are terminal failures.
            if ("cancelled".equals(state) || "failed".equals(state)) {
                batchManager.checkpoint(batch, Batch.ProcessingStep.UPLOADING, jobId);
                throw new IOException("MetaKat job " + jobId + " ended with state: " + state);
            }
            if (System.currentTimeMillis() >= deadline) {
                throw new IOException("Timed out waiting for MetaKat job " + jobId);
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
        Path modsFolder = result.getParent().resolve("mods");
        if (!Files.isDirectory(modsFolder)) {
            Path pending = batchFolder.resolve(RESULT_JSON + ".part");
            Files.copy(result, pending, StandardCopyOption.REPLACE_EXISTING);
            new JSONObject(Files.readString(pending, StandardCharsets.UTF_8));
            moveResult(pending, batchFolder.resolve(RESULT_JSON));
            return;
        }

        JSONObject metakat = new JSONObject(Files.readString(result, StandardCharsets.UTF_8));
        JSONArray elements = metakat.optJSONArray("elements");
        if (elements != null) {
            for (int i = 0; i < elements.length(); i++) {
                JSONObject element = elements.optJSONObject(i);
                if (element == null) {
                    continue;
                }
                String id = element.optString("id", "");
                if (id.isBlank()) {
                    continue;
                }
                Path modsFile = modsFolder.resolve(id + ".xml").normalize();
                if (!modsFolder.equals(modsFile.getParent())) {
                    throw new IOException("Invalid element id for MODS file: " + id);
                }
                if (Files.isRegularFile(modsFile)) {
                    element.put("mods", Files.readString(modsFile, StandardCharsets.UTF_8));
                }
            }
        }
        Path pending = batchFolder.resolve(RESULT_JSON + ".part");
        Files.writeString(pending, metakat.toString(2), StandardCharsets.UTF_8);
        moveResult(pending, batchFolder.resolve(RESULT_JSON));
    }

    private JSONArray toJobImages(List<Path> images) {
        JSONArray result = new JSONArray();
        for (int i = 0; i < images.size(); i++) {
            result.put(MetakatOperator.image(images.get(i).getFileName().toString(), i));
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

    private Path requireAlto(Path image, Path altoFolder, String imageExtension, String altoExtension) throws IOException {
        return siblingWithExtension(image, altoFolder, imageExtension, altoExtension)
                .orElseThrow(() -> new IOException("Missing ALTO file for image " + image.getFileName() + " in " + altoFolder));
    }

    private boolean hasExtension(Path path, String extension) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension);
    }

    private void update(Batch batch, String message) {
        stopIfRequested(batch);
        LOG.info("Batch id={} - {}", batch.getId(), message);
        batchManager.updateRunningLog(batch, message);
    }

    private void stopIfRequested(Batch batch) {
        if (Thread.currentThread().isInterrupted() || batchManager.isStopRequested(batch.getId())) {
            throw new BatchStoppedException(batch.getId());
        }
    }
}
