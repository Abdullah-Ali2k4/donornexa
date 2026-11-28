package org.donornexa.backend.service;

import org.apache.pdfbox.Loader;
import org.donornexa.backend.exception.FileStorageException;
import org.donornexa.backend.exception.InvalidUploadException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

@Service
public class FileStorageService {
    static final long MAX_UPLOAD_SIZE = 2L * 1024 * 1024;

    private final Path root;

    public FileStorageService(@Value("${donornexa.storage.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    public String storeLicence(MultipartFile file) {
        byte[] content = validateLicence(file);
        Path directory = root.resolve("licences");
        Path destination = directory.resolve(UUID.randomUUID() + ".pdf").normalize();
        ensureInsideRoot(destination);
        try {
            Files.createDirectories(directory);
            Files.write(destination, content, StandardOpenOption.CREATE_NEW);
        } catch (IOException exception) {
            throw new FileStorageException("Licence could not be stored", exception);
        }
        registerRollbackCleanup(destination);
        return root.relativize(destination).toString().replace('\\', '/');
    }

    public String storePhoto(MultipartFile file) {
        ValidatedPhoto photo = validatePhoto(file);
        Path directory = root.resolve("photos");
        Path destination = directory.resolve(UUID.randomUUID() + "." + photo.extension()).normalize();
        ensureInsideRoot(destination);
        try {
            Files.createDirectories(directory);
            Files.write(destination, photo.content(), StandardOpenOption.CREATE_NEW);
        } catch (IOException exception) {
            throw new FileStorageException("Photo could not be stored", exception);
        }
        registerRollbackCleanup(destination);
        return root.relativize(destination).toString().replace('\\', '/');
    }

    public StoredFile load(String relativePath) {
        Path path = resolve(relativePath);
        try {
            if (!Files.isRegularFile(path)) {
                return null;
            }
            return new StoredFile(Files.readAllBytes(path));
        } catch (IOException exception) {
            throw new FileStorageException("Licence could not be read", exception);
        }
    }

    public StoredPhoto loadPhoto(String relativePath) {
        if (relativePath == null || !relativePath.startsWith("photos/")) {
            return null;
        }
        Path path = resolve(relativePath);
        try {
            if (!Files.isRegularFile(path)) {
                return null;
            }
            String filename = path.getFileName().toString().toLowerCase(Locale.ROOT);
            String contentType = filename.endsWith(".png") ? "image/png" : "image/jpeg";
            return new StoredPhoto(Files.readAllBytes(path), contentType);
        } catch (IOException exception) {
            throw new FileStorageException("Photo could not be read", exception);
        }
    }

    public void deleteAfterCommit(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        Path path = resolve(relativePath);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new FileStorageException("Photo replacement requires a database transaction", null);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteQuietly(path);
            }
        });
    }

    private byte[] validateLicence(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidUploadException("Licence PDF is required");
        }
        if (file.getSize() > MAX_UPLOAD_SIZE) {
            throw new InvalidUploadException("Licence PDF must not exceed 2 MB");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank() || filename.contains("..")
                || filename.contains("/") || filename.contains("\\")
                || !filename.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new InvalidUploadException("Licence must have a safe .pdf filename");
        }
        if (!"application/pdf".equalsIgnoreCase(file.getContentType())) {
            throw new InvalidUploadException("Licence must be declared as application/pdf");
        }
        try {
            byte[] content = file.getBytes();
            try (var document = Loader.loadPDF(content)) {
                if (document.isEncrypted() || document.getNumberOfPages() == 0) {
                    throw new InvalidUploadException("Licence must be a readable, unencrypted PDF");
                }
            }
            return content;
        } catch (InvalidUploadException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new InvalidUploadException("Licence must contain valid PDF content");
        }
    }

    private ValidatedPhoto validatePhoto(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidUploadException("Photo is required");
        }
        if (file.getSize() > MAX_UPLOAD_SIZE) {
            throw new InvalidUploadException("Photo must not exceed 2 MB");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank() || filename.contains("..")
                || filename.contains("/") || filename.contains("\\")) {
            throw new InvalidUploadException("Photo filename is invalid");
        }

        String lowerName = filename.toLowerCase(Locale.ROOT);
        String extension = lowerName.endsWith(".png") ? "png"
                : lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ? "jpg" : null;
        if (extension == null) {
            throw new InvalidUploadException("Photo must use a .jpg, .jpeg, or .png filename");
        }

        String declaredType = file.getContentType();
        String declaredFormat = "image/png".equalsIgnoreCase(declaredType) ? "png"
                : "image/jpeg".equalsIgnoreCase(declaredType) ? "jpg" : null;
        if (declaredFormat == null || !declaredFormat.equals(extension)) {
            throw new InvalidUploadException("Photo filename and content type must identify the same image format");
        }

        try {
            byte[] content = file.getBytes();
            String actualFormat = detectImageFormat(content);
            if (!extension.equals(actualFormat)) {
                throw new InvalidUploadException("Photo content does not match its filename and content type");
            }
            return new ValidatedPhoto(content, extension);
        } catch (InvalidUploadException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new InvalidUploadException("Photo must contain a readable JPEG or PNG image");
        }
    }

    private String detectImageFormat(byte[] content) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) {
                throw new InvalidUploadException("Photo must contain a readable JPEG or PNG image");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new InvalidUploadException("Photo must contain a readable JPEG or PNG image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                reader.read(0);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                return "jpeg".equals(format) || "jpg".equals(format) ? "jpg"
                        : "png".equals(format) ? "png" : "unsupported";
            } finally {
                reader.dispose();
            }
        }
    }

    private Path resolve(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return root;
        }
        Path relative = Path.of(relativePath);
        if (relative.isAbsolute()) {
            throw new FileStorageException("Stored licence path is invalid", null);
        }
        Path resolved = root.resolve(relative).normalize();
        ensureInsideRoot(resolved);
        return resolved;
    }

    private void ensureInsideRoot(Path path) {
        if (!path.startsWith(root)) {
            throw new FileStorageException("Stored licence path is invalid", null);
        }
    }

    private void registerRollbackCleanup(Path path) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteQuietly(path);
            throw new FileStorageException("Licence storage requires a database transaction", null);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    deleteQuietly(path);
                }
            }
        });
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // The original transaction error remains the useful failure for the caller.
        }
    }

    public record StoredFile(byte[] content) {
    }

    public record StoredPhoto(byte[] content, String contentType) {
    }

    private record ValidatedPhoto(byte[] content, String extension) {
    }
}
