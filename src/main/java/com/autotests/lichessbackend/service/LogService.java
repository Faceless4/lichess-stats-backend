package com.autotests.lichessbackend.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;

@Slf4j
@Service
public class LogService {
    private static final int MAX_LINES = 200;
    private static final int MAX_BYTES = 256 * 1024;
    private final Path logFile;

    public LogService(@Value("${logging.file.name:logs/lichess-backend.log}") String filename) {
        logFile = Path.of(filename);
    }

    @PreAuthorize("hasRole('ADMIN')")
    public List<String> readLastLines() {
        try (var channel = FileChannel.open(logFile)) {
            long size = channel.size();
            long start = Math.max(0, size - MAX_BYTES);
            channel.position(start);
            var buffer = ByteBuffer.allocate((int) (size - start));
            while (buffer.hasRemaining() && channel.read(buffer) != -1) {
                // Read only the bounded tail, even if the log grows during this request.
            }
            String tail = new String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8);
            if (start > 0) {
                int firstNewline = tail.indexOf('\n');
                if (firstNewline < 0) {
                    return List.of("The final log line exceeds the display limit.");
                }
                tail = tail.substring(firstNewline + 1);
            }
            List<String> lines = tail.lines().toList();
            return List.copyOf(lines.subList(Math.max(0, lines.size() - MAX_LINES), lines.size()));
        } catch (NoSuchFileException exception) {
            return List.of("Log file does not exist yet.");
        } catch (IOException exception) {
            log.error("Failed to read log file", exception);
            return List.of("Failed to read application logs.");
        }
    }
}
