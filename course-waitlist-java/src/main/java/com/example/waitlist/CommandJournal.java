package com.example.waitlist;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Append-only log of accepted commands, replayed at startup to rebuild state.
 * Intended for one process at a time; an exclusive file lock rejects a second one.
 */
final class CommandJournal implements AutoCloseable {
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");
    private final FileChannel channel;

    private CommandJournal(FileChannel channel) {
        this.channel = channel;
    }

    /** Locks the journal, replays it into an empty offering and positions it for appending. */
    static CommandJournal open(Path path, String header, CourseOffering offering) throws IOException {
        boolean posix = path.getFileSystem().supportedFileAttributeViews().contains("posix");
        FileChannel channel = FileChannel.open(path,
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE),
                posix ? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(OWNER_ONLY)}
                        : new FileAttribute<?>[0]);
        boolean opened = false;
        try {
            lock(channel);
            if (posix) {
                Files.setPosixFilePermissions(path, OWNER_ONLY);
            }
            ByteBuffer content = ByteBuffer.allocate(Math.toIntExact(channel.size()));
            while (content.hasRemaining() && channel.read(content) >= 0) {
                // keep reading until the whole file is in memory
            }
            // Cut at the last newline byte BEFORE decoding: a crash can split a multi-byte character.
            int end = content.position();
            while (end > 0 && content.get(end - 1) != '\n') {
                end--;
            }
            List<String> lines = new String(content.array(), 0, end, StandardCharsets.UTF_8).lines().toList();
            if (!lines.isEmpty() && !lines.get(0).equals(header)) {
                throw new IOException("journal was written for a different course configuration");
            }
            for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
                replay(line, offering);
            }
            if (end > 0) {
                backup(path, content.array(), end);
            }
            channel.truncate(end);
            channel.position(end);
            CommandJournal journal = new CommandJournal(channel);
            if (lines.isEmpty()) {
                journal.append(header);
            }
            opened = true;
            return journal;
        } finally {
            if (!opened) {
                channel.close();
            }
        }
    }

    /** Atomically replaces PATH.bak with the content that has just replayed successfully. */
    private static void backup(Path path, byte[] content, int length) throws IOException {
        Path target = path.resolveSibling(path.getFileName() + ".bak");
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), "journal", ".tmp");
        Files.write(temp, Arrays.copyOf(content, length));
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
    }

    /** The lock is released when the channel closes, including when the process dies. */
    private static void lock(FileChannel channel) throws IOException {
        try {
            if (channel.tryLock() != null) {
                return;
            }
        } catch (OverlappingFileLockException exception) {
            throw new IOException("journal is already in use", exception);
        }
        throw new IOException("journal is already in use");
    }

    private static void replay(String line, CourseOffering offering) throws IOException {
        String[] parts = line.split(" ");
        if (parts.length >= 2 && parts[0].equals("register")) {
            offering.registerLearner(parts[1], Arrays.asList(parts).subList(2, parts.length));
        } else if (parts.length == 2 && parts[0].equals("enroll")) {
            offering.enroll(parts[1]);
        } else if (parts.length == 2 && parts[0].equals("drop")) {
            offering.drop(parts[1]);
        } else {
            throw new IOException("corrupt journal entry");
        }
    }

    /** Writes one line and forces it to disk before returning. */
    void append(String line) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap((line + "\n").getBytes(StandardCharsets.UTF_8));
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        channel.force(true);
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
