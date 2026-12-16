package cz.technecium.openchessdb.engine;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * A stand-in for a UCI engine, run as a real process by the tests. It "analyses" by reporting,
 * for ever deeper depths, lines made of the first legal moves of the position: rank r starts with
 * the r-th legal move and scores 50 - 20 * r centipawns, except that depth 4 reports a mate.
 * It also prints the kinds of lines a real engine mixes in.
 */
public final class FakeEngine {
    private static volatile boolean searching;
    private static Thread search;

    /** The command that runs this fake engine in a JVM like the current one. */
    public static List<String> command() {
        String java = ProcessHandle.current().info().command().orElse("java");
        return List.of(java, "-cp", System.getProperty("java.class.path"), FakeEngine.class.getName());
    }

    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String fen = Board.START_FEN;
        int multiPv = 1;
        for (String line; (line = in.readLine()) != null; ) {
            if (line.equals("uci")) {
                System.out.println("id name FakeFish 1.0\nid author nobody\noption name MultiPV type spin default 1 min 1 max 256\noption name UCI_Chess960 type check default false\nuciok");
            } else if (line.equals("isready")) {
                System.out.println("readyok");
            } else if (line.startsWith("setoption name MultiPV value ")) {
                multiPv = Integer.parseInt(line.substring(29).trim());
            } else if (line.startsWith("setoption name SyzygyPath value ")) {
                System.out.println("info string Found 0 tablebase files in " + line.substring(32));
            } else if (line.startsWith("setoption name Syzygy50MoveRule value ")) {
                System.out.println("info string fifty-move rule " + line.substring(38));
            } else if (line.startsWith("setoption name Nonsense")) {
                System.out.println("No such option: Nonsense");
            } else if (line.startsWith("setoption")) {
                System.out.println("info string unknown option ignored");
            } else if (line.startsWith("position fen ")) {
                fen = line.substring(13);
            } else if (line.equals("go infinite")) {
                String position = fen;
                int lines = multiPv;
                searching = true;
                search = new Thread(() -> search(position, lines));
                search.start();
            } else if (line.equals("stop")) {
                searching = false;
                search.join();
                System.out.println("info depth 99 multipv 1 score cp 999 nodes 1 nps 1 pv a1a1"); // straggler of the old search
                System.out.println("bestmove 0000");
            } else if (line.equals("quit")) {
                searching = false;
                return;
            }
            System.out.flush();
        }
    }

    private static void search(String fen, int lines) {
        Board start = Board.fromFen(fen);
        int[] legal = new int[Board.MAX_MOVES];
        int n = start.legalMoves(legal);
        for (int depth = 1; searching && depth <= 200; depth++) {
            System.out.println("info string thinking about " + fen);
            System.out.println("info depth " + depth + " currmove a2a3 currmovenumber 1");
            for (int rank = 1; rank <= Math.min(lines, n); rank++) {
                List<String> pv = new ArrayList<>();
                Board b = start.copy();
                int move = legal[rank - 1];
                for (int i = 0; i < Math.min(depth, 6); i++) {
                    pv.add(Move.uci(move));
                    b.make(move);
                    int[] next = new int[Board.MAX_MOVES];
                    if (b.legalMoves(next) == 0) {
                        break;
                    }
                    move = next[0];
                }
                String score = depth == 4 && rank == 1 ? "mate 3" : "cp " + (50 - 20 * rank);
                System.out.println("info depth " + depth + " seldepth " + (depth + 2) + " multipv " + rank + " score " + score
                        + (depth == 2 ? " upperbound" : "") + " nodes " + depth * 1000 + " nps 123456 hashfull 1 tbhits 0 time "
                        + depth + " pv " + String.join(" ", pv));
            }
            System.out.flush();
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                return;
            }
        }
    }
}
