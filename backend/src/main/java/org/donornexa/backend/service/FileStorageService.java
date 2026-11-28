package org.donornexa.backend.service;

import org.apache.pdfbox.Loader;
import org.donornexa.backend.exception.FileStorageException;
import org.donornexa.backend.exception.InvalidUploadException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;

@Service
public class FileStorageService {
    static final long MAX_LICENCE_SIZE = 2L * 1024 * 1024;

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

    private byte[] validateLicence(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidUploadException("Licence PDF is required");
        }
        if (file.getSize() > MAX_LICENCE_SIZE) {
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
}
