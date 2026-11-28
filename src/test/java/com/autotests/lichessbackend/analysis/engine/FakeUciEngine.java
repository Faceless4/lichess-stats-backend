package com.autotests.lichessbackend.analysis.engine;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Separate child process so timeouts and process cleanup are exercised, without mocking Process. */
public class FakeUciEngine {
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        var reader = new BufferedReader(new InputStreamReader(System.in));
        for (String command; (command = reader.readLine()) != null; ) {
            if (command.equals("uci")) {
                if (mode.equals("HANG_START")) { Thread.sleep(60_000); return; }
                System.out.println("id name Stockfish test fixture");
                for (String option : new String[]{"Threads", "Hash", "MultiPV", "UCI_LimitStrength"}) {
                    System.out.println("option name " + option + " type spin default 1");
                }
                System.out.println("uciok");
            } else if (command.equals("isready")) System.out.println("readyok");
            else if (command.startsWith("go ")) {
                switch (mode) {
                    case "HANG_SEARCH" -> { Thread.sleep(60_000); return; }
                    case "EXIT" -> { return; }
                    case "FLOOD" -> System.out.println("x".repeat(20000));
                    default -> {
                        String move = command.contains("searchmoves ") ? command.substring(command.indexOf("searchmoves ") + 12) : "e2e4";
                        String continuation = move.equals("d2d4") ? "d7d5" : "e7e5";
                        if (mode.equals("ILLEGAL_PV")) continuation = "e7e3";
                        System.out.println("info depth 3 multipv 1 score cp 900 lowerbound pv " + move);
                        if (!mode.equals("BOUND_ONLY")) {
                            String score = mode.equals("MATE") ? "mate -3" : "cp 42";
                            System.out.println("info depth 7 seldepth 9 multipv 1 score " + score + " nodes 100 time 10 pv " + move + " " + continuation);
                        }
                        System.out.println("bestmove " + move);
                    }
                }
            }
            System.out.flush();
        }
    }
}
