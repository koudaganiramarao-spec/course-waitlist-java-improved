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
import java.util.zip.CRC32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Append-only log of accepted commands, replayed at startup to rebuild state.
 * Intended for one process at a time; an exclusive file lock rejects a second one.
 */
final class CommandJournal implements AutoCloseable {
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");
    private static final Logger LOG = LoggerFactory.getLogger(CommandJournal.class);
    private static final int WARN_ENTRIES = 10_000;
    private static final long MIN_FREE_BYTES = 1_048_576;
    private final FileChannel channel;
    private final CourseOffering offering;
    private final Path path;

    private CommandJournal(FileChannel channel, CourseOffering offering, Path path) {
        this.channel = channel;
        this.offering = offering;
        this.path = path;
    }

    /** True while the journal is open, writable and its disk has some free space left. */
    boolean isWritable() {
        try {
            return channel.isOpen() && Files.isWritable(path)
                    && Files.getFileStore(path).getUsableSpace() > MIN_FREE_BYTES;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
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
            long replayStarted = System.nanoTime();
            offering.setReplaying(true);
            try {
                for (int i = 1; i < lines.size(); i++) {
                    replay(verified(lines.get(i), i + 1), offering);
                }
            } finally {
                offering.setReplaying(false);
            }
            offering.journalReplayed(Math.max(0, lines.size() - 1), System.nanoTime() - replayStarted);
            if (lines.size() > WARN_ENTRIES) {
                LOG.warn("journal_large entries={} consider archiving it while the service is stopped", lines.size());
            }
            if (end > 0) {
                backup(path, content.array(), end);
            }
            channel.truncate(end);
            channel.position(end);
            CommandJournal journal = new CommandJournal(channel, offering, path);
            offering.setJournalCheck(journal::isWritable);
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

    /** Keeps PATH.bak (and the previous one as PATH.bak.1) from content that has just replayed successfully. */
    private static void backup(Path path, byte[] content, int length) throws IOException {
        Path target = path.resolveSibling(path.getFileName() + ".bak");
        byte[] current = Arrays.copyOf(content, length);
        if (Files.exists(target)) {
            if (Arrays.equals(Files.readAllBytes(target), current)) {
                return; // nothing new to save, so keep the older backup
            }
            Files.move(target, path.resolveSibling(path.getFileName() + ".bak.1"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), "journal", ".tmp");
        Files.write(temp, current);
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

    /** Prefixes a command with its CRC-32 so silent corruption is detected at replay. */
    static String encode(String command) {
        return String.format("%08x %s", checksum(command), command);
    }

    private static long checksum(String text) {
        CRC32 crc = new CRC32();
        crc.update(text.getBytes(StandardCharsets.UTF_8));
        return crc.getValue();
    }

    /** Verifies the checksum and returns the command, or fails closed. */
    private static String verified(String line, int lineNumber) throws IOException {
        if (line.length() > 9 && line.charAt(8) == ' ') {
            try {
                if (Long.parseLong(line.substring(0, 8), 16) == checksum(line.substring(9))) {
                    return line.substring(9);
                }
            } catch (NumberFormatException ignored) {
                // falls through to the error below
            }
        }
        throw new IOException("journal entry " + lineNumber + " failed its checksum; restore from the .bak file");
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

    /** Saves one accepted command, with its checksum, and forces it to disk. */
    void record(String command) throws IOException {
        try {
            append(encode(command));
        } catch (IOException exception) {
            offering.journalWriteFailed();
            throw exception;
        }
        offering.journalAppended();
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
