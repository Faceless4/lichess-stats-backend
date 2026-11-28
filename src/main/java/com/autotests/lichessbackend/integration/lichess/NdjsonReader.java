package com.autotests.lichessbackend.integration.lichess;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

public final class NdjsonReader {
    public static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;
    public static final int MAX_LINE_BYTES = 256 * 1024;

    private NdjsonReader() {}

    public static void read(InputStream source, int maxRecords, Consumer<String> consumer) throws IOException {
        var input = new BufferedInputStream(source);
        var line = new ByteArrayOutputStream();
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        int bytes = 0;
        int records = 0;
        int value;
        while ((value = input.read()) != -1) {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0) {
                throw new IOException("Lichess response interrupted or exceeded its processing deadline");
            }
            if (++bytes > MAX_RESPONSE_BYTES) throw new IOException("Lichess response exceeds size limit");
            if (value == '\n') {
                if (emit(line, consumer) && ++records > maxRecords) throw new IOException("Too many Lichess records");
                line.reset();
            } else {
                if (line.size() >= MAX_LINE_BYTES) throw new IOException("Lichess record exceeds size limit");
                line.write(value);
            }
        }
        if (emit(line, consumer) && ++records > maxRecords) throw new IOException("Too many Lichess records");
    }

    private static boolean emit(ByteArrayOutputStream line, Consumer<String> consumer) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(line.toByteArray())).toString();
        if (text.isBlank()) return false;
        consumer.accept(text);
        return true;
    }
}
