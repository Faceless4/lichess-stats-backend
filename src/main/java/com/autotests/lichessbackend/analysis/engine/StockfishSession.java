package com.autotests.lichessbackend.analysis.engine;

import com.github.bhlangonijr.chesslib.move.Move;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** A session belongs to one analysis task. Every blocking operation has a deadline. */
public final class StockfishSession implements ChessEngine {
    private static final String EOF = "\0EOF";
    private final EngineLimits limits;
    private final Duration commandTimeout;
    private final Process process;
    private final BufferedWriter input;
    private final BlockingQueue<String> lines = new ArrayBlockingQueue<>(256);
    private final AtomicReference<Throwable> readerFailure = new AtomicReference<>();
    private String name;

    public StockfishSession(List<String> command, EngineLimits limits, Duration commandTimeout) {
        this.limits = limits;
        this.commandTimeout = commandTimeout;
        if (commandTimeout.toMillis() < 100 || commandTimeout.toSeconds() > 30) {
            throw new IllegalArgumentException("Invalid UCI command timeout");
        }
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new EngineException("Cannot start Stockfish; check STOCKFISH_PATH", failure);
        }
        Thread.ofVirtual().name("stockfish-output-" + process.pid()).start(this::readOutput);
        try { initialize(); } catch (RuntimeException failure) { close(); throw failure; }
    }

    private void initialize() {
        send("uci");
        var options = new HashSet<String>();
        long deadline = deadline(commandTimeout);
        for (String line; !(line = next(deadline)).equals("uciok"); ) {
            if (line.startsWith("id name ")) name = line.substring(8).strip();
            if (line.startsWith("option name ") && line.contains(" type ")) {
                options.add(line.substring(12, line.indexOf(" type ")));
            }
        }
        if (name == null || !name.startsWith("Stockfish") || name.length() > 255 ||
                !options.containsAll(List.of("Threads", "Hash", "MultiPV", "UCI_LimitStrength"))) {
            throw new EngineException("Executable is not a supported Stockfish UCI engine");
        }
        send("setoption name Threads value " + limits.threads());
        send("setoption name Hash value " + limits.hashMb());
        send("setoption name MultiPV value 1");
        send("setoption name UCI_LimitStrength value false");
        if (options.contains("Skill Level")) send("setoption name Skill Level value 20");
        if (options.contains("Ponder")) send("setoption name Ponder value false");
        if (options.contains("UCI_Chess960")) send("setoption name UCI_Chess960 value false");
        ready();
    }

    @Override public String name() { return name; }

    @Override
    public EngineEvaluation evaluate(EnginePosition position, String restrictedMove) {
        var board = position.board();
        if (board.legalMoves().isEmpty()) throw new EngineException("Cannot search a terminal position");
        if (restrictedMove != null && (!EnginePosition.UCI_MOVE.matcher(restrictedMove).matches() ||
                !board.legalMoves().contains(new Move(restrictedMove, board.getSideToMove())))) {
            throw new EngineException("Restricted search move is not legal");
        }
        try {
            // Reset search state for comparable bounded searches; replay still preserves game history.
            send("ucinewgame");
            ready();
            send(position.command());
            send("go movetime " + limits.moveTimeMs() + (restrictedMove == null ? "" : " searchmoves " + restrictedMove));
            long deadline = deadline(Duration.ofMillis(limits.moveTimeMs()).plus(commandTimeout));
            var exact = new HashMap<String, EngineEvaluation>();
            while (true) {
                String line = next(deadline);
                if (line.startsWith("bestmove ")) {
                    String move = line.split("\\s+")[1];
                    var result = exact.get(move);
                    if (result == null || (restrictedMove != null && !restrictedMove.equals(move))) {
                        throw new EngineException("Stockfish did not return an exact score for its best move");
                    }
                    var variationBoard = board.clone();
                    for (String uci : result.pv()) {
                        var step = new Move(uci, variationBoard.getSideToMove());
                        if (!variationBoard.legalMoves().contains(step) || !variationBoard.doMove(step, true)) {
                            throw new EngineException("Stockfish returned an illegal principal variation");
                        }
                    }
                    return result;
                }
                UciInfo.parse(line).ifPresent(info -> exact.put(info.bestMove(), info));
            }
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private void ready() {
        send("isready");
        long deadline = deadline(commandTimeout);
        while (!next(deadline).equals("readyok")) { }
    }

    private void send(String command) {
        var write = new FutureTask<Void>(() -> { input.write(command); input.newLine(); input.flush(); return null; });
        Thread.ofVirtual().name("stockfish-input-" + process.pid()).start(write);
        try {
            write.get(commandTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            close();
            throw new EngineException("Stockfish search interrupted", interrupted);
        } catch (ExecutionException | TimeoutException failure) {
            close();
            throw new EngineException("Stockfish did not accept a UCI command", failure);
        }
    }

    private String next(long deadline) {
        if (readerFailure.get() != null) throw new EngineException("Stockfish output failed", readerFailure.get());
        try {
            long remaining = deadline - System.nanoTime();
            String line = remaining <= 0 ? null : lines.poll(remaining, TimeUnit.NANOSECONDS);
            if (line == null) throw new EngineException("Stockfish exceeded the UCI response deadline");
            if (line.equals(EOF)) throw new EngineException("Stockfish exited before completing the search");
            if (line.startsWith("info string CRITICAL ERROR")) throw new EngineException("Stockfish rejected the position or command");
            return line;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new EngineException("Stockfish search interrupted", interrupted);
        }
    }

    private void readOutput() {
        try (var output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            var line = new StringBuilder();
            for (int character; (character = output.read()) != -1; ) {
                if (character == '\n') {
                    if (!lines.offer(line.toString())) throw new IOException("UCI output queue overflow");
                    line.setLength(0);
                } else if (character != '\r') {
                    if (character == 0 || line.length() >= 16384) throw new IOException("Invalid or oversized UCI output line");
                    line.append((char) character);
                }
            }
            if (!line.isEmpty() && !lines.offer(line.toString())) throw new IOException("UCI output queue overflow");
        } catch (IOException failure) {
            readerFailure.set(failure);
            process.destroyForcibly();
        } finally { lines.offer(EOF); }
    }

    private static long deadline(Duration duration) { return System.nanoTime() + duration.toNanos(); }

    @Override
    public void close() {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        boolean interrupted = Thread.interrupted();
        try { process.waitFor(1, TimeUnit.SECONDS); }
        catch (InterruptedException stopped) { interrupted = true; }
        finally { if (interrupted) Thread.currentThread().interrupt(); }
    }
}
