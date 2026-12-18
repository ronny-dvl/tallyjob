package com.tallyjob.imports.internal;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Content-addressed source bytes, outside HTTP resources; never uses the supplied filename as a path. */
@Component
public class RawImportStorage {
    private final Path root;

    public RawImportStorage(@Value("${tallyjob.imports.storage-directory}") String directory) {
        root = Path.of(directory).toAbsolutePath().normalize();
    }

    public String save(UUID user, String hash, byte[] bytes) throws IOException {
        String key = user + "/" + hash + ".json";
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) throw new IllegalArgumentException("Invalid storage key");
        Files.createDirectories(target.getParent());
        if (Files.getFileStore(target.getParent()).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
            Files.setPosixFilePermissions(target.getParent(), PosixFilePermissions.fromString("rwx------"));
        }
        if (Files.exists(target)) {
            if (!ImportJson.hash(Files.readAllBytes(target)).equals(hash)) throw new IOException("Stored source hash mismatch");
            return key;
        }
        Path temporary = Files.createTempFile(target.getParent(), "receipt-", ".tmp");
        try {
            if (Files.getFileStore(temporary).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-------"));
            Files.write(temporary, bytes);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(temporary); }
        return key;
    }
}
