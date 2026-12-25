package cz.openchessdb.analysis;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Comments a game the way an annotator with an engine would: it has every position of the main
 * line evaluated, marks the moves that give something away ({@code ?!}, {@code ?}, {@code ??})
 * and the hard-to-find good ones ({@code !}), says in words what a bad move loses or misses, and
 * adds the better move with its line as a variation.
 *
 * <p>It works in three steps, so that the engine can run off the thread of the user interface:
 * {@link #mainLine} takes what is to be commented out of the game, {@link #evaluate} asks the
 * engine about every position, {@link #comment} turns the answers into notes, and {@link #apply}
 * writes the notes into the game.
 *
 * <p>How bad a move is is measured in chances to win, not in pawns: giving up a pawn's worth
 * matters in an equal position and not in one that is won anyway.
 */
public final class Annotator {
    /** How much of the chances to win, in points of a hundred, a move gives away to earn each mark. */
    static final double INACCURACY = 7, MISTAKE = 13, BLUNDER = 22;
    /** How far ahead of every other move a move has to be to be called the only one. */
    private static final double ONLY_MOVE = 18;
    /** The longest mate that is spoken of as a mate; a longer one is a lost position like another. */
    private static final int LONGEST_MATE = 6;
    private static final int[] VALUE = {0, 1, 3, 3, 5, 9, 0};

    /** Evaluates a position: the best lines for the side to move, the best first; fewer than asked for if there are fewer moves. */
    public interface Evaluator {
        List<EngineLine> evaluate(Board position, int lines) throws IOException, InterruptedException;
    }

    /** Hears how far the evaluation got. */
    public interface Progress {
        void evaluated(int positions, int of);
    }

    /**
     * @param white   comment White's moves
     * @param black   comment Black's moves
     * @param engine  the engine's name, for the note at the end of the game
     * @param seconds how long the engine looked at each position, for that note
     */
    public record Options(boolean white, boolean black, String engine, double seconds, Show show) {
        /** Options that write all the annotator has to say, as it did before there was a choice. */
        public Options(boolean white, boolean black, String engine, double seconds) {
            this(white, black, engine, seconds, Show.USUAL);
        }
    }

    /** At which moves the engine's line goes into the game as a variation. */
    public enum Lines {
        /** At none. */
        NONE,
        /** Where the move played gave something away, and where a mate was missed. */
        MISTAKES,
        /** Wherever the engine would have played another move. */
        EVERY_MOVE
    }

    /**
     * What of the engine's findings is written into the game.
     *
     * @param symbols the marks of the moves (! ? ?? ...) and the symbols for the position (= ± +-)
     * @param words   the comments in words: what a move loses, why it is good
     * @param scores  the engine's evaluation in numbers after every move looked at, and at the end of a variation
     * @param lines   where the engine's line is added as a variation
     */
    public record Show(boolean symbols, boolean words, boolean scores, Lines lines) {
        public static final Show USUAL = new Show(true, true, false, Lines.MISTAKES);
    }

    /**
     * The main line of a game.
     *
     * @param boards the position before each move, and after the last one
     * @param moves  the moves, one fewer than the positions
     */
    public record Line(List<Board> boards, List<Integer> moves) {}

    /**
     * What is to be written at one move of the main line.
     *
     * @param ply            which move: 0 is the first of the game
     * @param symbol         1 to 6 for ! ? !! ?? !? ?!, or 0 for none
     * @param evaluation     the symbol for the position after the move ($14 and the like), or 0
     * @param comment        the text after the move, or null
     * @param line           a better line, to be added as a variation: its moves from the position before the move; may be empty
     * @param lineIntro      the text before that variation, or null
     * @param lineEvaluation the symbol for the position that variation leads to, or 0
     * @param lineScore      the engine's evaluation of that variation in numbers, to be written at its end, or null
     * @param score          the engine's evaluation of the position after the move in numbers, to be written before the comment, or null
     */
    public record Note(int ply, int symbol, int evaluation, String comment, List<Integer> line, String lineIntro, int lineEvaluation,
            String lineScore, String score) {
        Note(int ply, int symbol, int evaluation, String comment, List<Integer> line, String lineIntro, int lineEvaluation) {
            this(ply, symbol, evaluation, comment, line, lineIntro, lineEvaluation, null, null);
        }
    }

    /**
     * @param notes   the notes, in the order of the moves
     * @param summary the note for the end of the game: who played how well
     */
    public record Result(List<Note> notes, String summary) {}

    /** What a bad move did wrong, as far as it can be told. */
    public enum Kind { ALLOWS_MATE, MISSED_MATE, LOSES_MATERIAL, MISSED_GAIN, OTHER }

    /**
     * How good one move of the main line was, in numbers.
     *
     * @param ply            which move: 0 is the first of the game
     * @param white          whether White played it
     * @param move           the move
     * @param best           the move the engine would have played
     * @param loss           how much of the chances to win, in points of a hundred, the move gave away
     * @param accuracy       the move's precision, 0 to 100
     * @param grade          0 for an inaccuracy, 1 for a mistake, 2 for a blunder, -1 for a move that is none of these
     * @param kind           what a bad move did wrong; null for a move that is not bad
     * @param standingBefore how the player stood with the best move: 2 won, 1 better, 0 about equal, -1 worse, -2 lost
     * @param standingAfter  how the player stood after the move played
     */
    public record Mark(int ply, boolean white, int move, int best, double loss, double accuracy, int grade, Kind kind,
            int standingBefore, int standingAfter) {}

    private Annotator() {}

    /** The main line of the game. */
    public static Line mainLine(GameTree tree) {
        List<Board> boards = new ArrayList<>();
        List<Integer> moves = new ArrayList<>();
        boards.add(tree.root().board());
        for (MoveNode n = tree.root().next(); n != null; n = n.next()) {
            moves.add(n.move());
            boards.add(n.board());
        }
        return new Line(boards, moves);
    }

    /**
     * Has every position of the line evaluated, from the last one back - what the engine learnt
     * about a position helps it with the one before.
     *
     * @return for each position the engine's lines; none for a position in which the game is over
     */
    public static List<List<EngineLine>> evaluate(Line line, Evaluator evaluator, Progress progress) throws IOException, InterruptedException {
        return evaluate(line, evaluator, progress, 0);
    }

    /** The first half-move of the line that belongs to the move of this number or a later one; the length of the line if there is none. */
    public static int fromPly(Line line, int moveNumber) {
        for (int ply = 0; ply < line.moves().size(); ply++) {
            if (line.boards().get(ply).fullmove() >= moveNumber) {
                return ply;
            }
        }
        return line.moves().size();
    }

    /**
     * As above, from a half-move of the line on: the positions before it are not looked at, and so
     * the moves before it get no notes.
     */
    public static List<List<EngineLine>> evaluate(Line line, Evaluator evaluator, Progress progress, int fromPly)
            throws IOException, InterruptedException {
        int n = line.boards().size();
        List<List<EngineLine>> lines = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            lines.add(List.of());
        }
        int first = Math.max(0, Math.min(fromPly, n));
        for (int i = n - 1; i >= first; i--) {
            Board board = line.boards().get(i);
            if (board.legalMoves(new int[Board.MAX_MOVES]) > 0) {
                lines.set(i, evaluator.evaluate(board, 2));
            }
            if (progress != null) {
                progress.evaluated(n - i, n - first);
            }
        }
        return lines;
    }

    // --- how good a position is ---

    /** An evaluation as the side that just moved, or is to move, sees it: in hundredths of a pawn, or as a mate. */
    private record Eval(int cp, int mate, int mateFor) {
        /** {@code mateFor}: 1 if this side mates in {@code mate} moves, -1 if it gets mated, 0 if no mate is seen. */
        static Eval of(EngineLine line) {
            if (line.mate() != null) {
                return new Eval(0, Math.abs(line.mate()), line.mate() > 0 ? 1 : -1);
            }
            return new Eval(line.cp(), 0, 0);
        }

        Eval other() {
            return new Eval(-cp, mate, -mateFor);
        }

        /** The chances to win, 0 to 100, as engines' evaluations turn out in games between people. */
        double win() {
            if (mateFor != 0) {
                return mateFor > 0 ? 100 : 0;
            }
            double c = Math.max(-1000, Math.min(1000, cp));
            return 50 + 50 * (2 / (1 + Math.exp(-0.00368208 * c)) - 1);
        }

        /** The evaluation in pawns; a mate counts as many. */
        double pawns() {
            return mateFor != 0 ? 30 * mateFor : cp / 100.0;
        }

        /** 2 won, 1 better, 0 about equal, -1 worse, -2 lost. */
        int standing() {
            if (mateFor != 0) {
                return 2 * mateFor;
            }
            return cp >= 300 ? 2 : cp >= 100 ? 1 : cp > -100 ? 0 : cp > -300 ? -1 : -2;
        }

        /** The symbol for the position, given who "this side" is: $10 =, $14 and $15 a little better, $16 and $17 better, $18 and $19 winning. */
        int symbol(boolean white) {
            int c = mateFor != 0 ? 100_000 * mateFor : cp;
            if (!white) {
                c = -c;
            }
            int size = Math.abs(c);
            return size < 30 ? 10 : (size < 100 ? 14 : size < 300 ? 16 : 18) + (c > 0 ? 0 : 1);
        }
    }

    // --- the notes ---

    /** Turns the evaluations of the positions into notes on the moves. */
    public static Result comment(Line game, List<List<EngineLine>> evals, Options options) {
        return notes(game, evals, options, null);
    }

    /** Every move of the line the engine has an opinion on, with how good it was. */
    public static List<Mark> marks(Line game, List<List<EngineLine>> evals) {
        List<Mark> all = new ArrayList<>();
        notes(game, evals, new Options(true, true, "", 0), all);
        return all;
    }

    private static Result notes(Line game, List<List<EngineLine>> evals, Options options, List<Mark> all) {
        List<Note> notes = new ArrayList<>();
        int[][] marks = new int[2][3];
        double[] accuracy = new double[2];
        int[] counted = new int[2];
        for (int ply = 0; ply < game.moves().size(); ply++) {
            Board before = game.boards().get(ply), after = game.boards().get(ply + 1);
            boolean white = before.whiteToMove();
            List<EngineLine> lines = evals.get(ply), replies = evals.get(ply + 1);
            if (lines.isEmpty() || !(white ? options.white() : options.black())) {
                continue;
            }
            int move = game.moves().get(ply);
            if (move == Move.NULL) {
                continue; // a pass is no move to judge: it stands for the terms of a game at odds, or for a move that is not known
            }
            List<Integer> bestLine = moves(before, lines.get(0).moves());
            if (bestLine.isEmpty()) {
                continue; // a line that cannot be played: not an answer to this position
            }
            Eval best = Eval.of(lines.get(0));
            Eval played;
            List<Integer> refutation = List.of();
            if (replies.isEmpty()) {
                // the game is over: the move mated, or it was the last before stalemate
                played = after.inCheck() ? new Eval(0, 0, 1) : new Eval(0, 0, 0);
            } else {
                played = Eval.of(replies.get(0)).other();
                refutation = moves(after, replies.get(0).moves());
            }
            boolean isBest = bestLine.get(0) == move;
            double loss = isBest ? 0 : Math.max(0, best.win() - played.win());
            int side = white ? 0 : 1;
            double precision = Math.max(0, Math.min(100, 103.1668 * Math.exp(-0.04354 * loss) - 3.1669));
            accuracy[side] += precision;
            counted[side]++;

            Note note;
            Kind[] kind = new Kind[1];
            int grade = loss >= BLUNDER ? 2 : loss >= MISTAKE ? 1 : loss >= INACCURACY ? 0 : -1;
            if (loss >= INACCURACY) {
                marks[side][grade]++;
                // what the other side has just taken is not won by taking back
                int pending = ply == 0 ? 0 : Math.max(0, material(game.boards().get(ply - 1), white) - material(before, white));
                note = bad(ply, grade, before, pending, move, best, bestLine, played, refutation, kind);
            } else if (isBest) {
                note = good(ply, game, best, bestLine, lines.size() > 1 ? Eval.of(lines.get(1)) : null);
            } else {
                note = fasterMate(ply, before, best, bestLine, played);
            }
            Show show = options.show();
            List<Integer> every = show.lines() == Lines.EVERY_MOVE && !isBest ? shown(new Playout(before, bestLine), best) : List.of();
            note = chosen(note, ply, white, show, played, best, every);
            if (note != null) {
                notes.add(note);
            }
            if (all != null) {
                all.add(new Mark(ply, white, move, bestLine.get(0), loss, precision, grade, kind[0], best.standing(), played.standing()));
            }
        }
        StringBuilder summary = new StringBuilder(t("annot.summary", options.engine(), options.seconds()));
        if (options.white() && counted[0] > 0) {
            summary.append(' ').append(t("annot.summary.white", Math.round(accuracy[0] / counted[0]), marks[0][0], marks[0][1], marks[0][2]));
        }
        if (options.black() && counted[1] > 0) {
            summary.append(' ').append(t("annot.summary.black", Math.round(accuracy[1] / counted[1]), marks[1][0], marks[1][1], marks[1][2]));
        }
        return new Result(notes, summary.toString());
    }

    /**
     * What of a note is written, as the user chose it - and what is written where there is no note:
     * the evaluation in numbers, and the engine's line at a move that was not its first choice.
     *
     * @param note  what the annotator has to say on the move, or null
     * @param every the engine's line for a move it would not have played, if such lines are asked for; else empty
     * @return the note to write, or null if nothing of it is asked for
     */
    private static Note chosen(Note note, int ply, boolean white, Show show, Eval played, Eval best, List<Integer> every) {
        int symbol = note != null && show.symbols() ? note.symbol() : 0;
        int evaluation = note != null && show.symbols() ? note.evaluation() : 0;
        String comment = note != null && show.words() ? note.comment() : null;
        String score = show.scores() ? score(played, white) : null;
        List<Integer> line = show.lines() == Lines.NONE ? List.<Integer>of() : note != null && !note.line().isEmpty() ? note.line() : every;
        boolean own = note != null && line == note.line();
        String intro = own && show.words() ? note.lineIntro() : null;
        int lineEvaluation = line.isEmpty() || !show.symbols() ? 0 : own ? note.lineEvaluation() : best.symbol(white);
        String lineScore = line.isEmpty() || !show.scores() ? null : score(best, white);
        if (symbol == 0 && evaluation == 0 && comment == null && score == null && line.isEmpty()) {
            return null;
        }
        return new Note(ply, symbol, evaluation, comment, line, intro, lineEvaluation, lineScore, score);
    }

    /** An evaluation in numbers as White sees it, whoever's it is: "+0.35", "-1.20", "#3" (White mates in 3), "#-2". */
    private static String score(Eval eval, boolean white) {
        int sign = white ? 1 : -1;
        if (eval.mateFor != 0) {
            return eval.mate == 0 ? "#" : "#" + sign * eval.mateFor * eval.mate;
        }
        return String.format(java.util.Locale.ROOT, "%+.2f", sign * eval.cp / 100.0);
    }

    /** A move that gives something away: its mark, what it loses in words, and the better move as a variation. */
    private static Note bad(int ply, int grade, Board before, int pending, int move, Eval best, List<Integer> bestLine, Eval played,
            List<Integer> refutation, Kind[] kind) {
        boolean white = before.whiteToMove();
        kind[0] = Kind.OTHER;
        List<Integer> playedLine = new ArrayList<>(refutation.size() + 1);
        playedLine.add(move);
        playedLine.addAll(refutation);
        Playout good = new Playout(before, bestLine), actual = new Playout(before, playedLine);
        int gained = good.balance(white), kept = actual.balance(white);

        // a loss of material explains a move if it is as large as the move is bad; a pawn does not explain a lost game
        String change = grade > 0 ? standingChange(best.standing(), played.standing()) : null;
        // and it has to show in the evaluation: what a line wins eight moves on may be taken back in the ninth
        int claimed = gained - kept;
        boolean explains = claimed >= 1 && best.pawns() - played.pawns() >= 0.6 * claimed && (claimed >= (grade == 2 ? 2 : 1) || change == null);
        String text = null;
        if (played.mateFor < 0 && best.mateFor >= 0 && played.mate <= LONGEST_MATE) {
            text = t("annot.allowsMate", played.mate);
            kind[0] = Kind.ALLOWS_MATE;
        } else if (best.mateFor > 0 && played.mateFor <= 0 && best.mate <= LONGEST_MATE) {
            text = t("annot.missedMate", best.mate);
            kind[0] = Kind.MISSED_MATE;
        } else if (explains && kept <= -1 && !refutation.isEmpty()) {
            // the move loses material, and the answer to it shows how
            kind[0] = Kind.LOSES_MATERIAL;
            Board after = actual.boards.get(1);
            String reply = numbered(after, refutation.get(0));
            String what = gained >= 0 ? what(actual.lost(white), actual.lost(!white), false) : amount(gained - kept, false);
            int fork = fork(after, refutation.get(0));
            text = fork == 1 ? t("annot.loses.fork", what, reply) : fork == 2 ? t("annot.loses.double", what, reply) : t("annot.loses", what, reply);
        } else if (explains && gained - pending >= 1) {
            // the better move wins material, this one does not
            kind[0] = Kind.MISSED_GAIN;
            String what = kept <= 0 && pending == 0 ? what(good.lost(!white), good.lost(white), true) : amount(gained - Math.max(kept, pending), true);
            String better = numbered(before, bestLine.get(0));
            int fork = fork(before, bestLine.get(0));
            text = fork == 1 ? t("annot.missedGain.fork", what, better) : fork == 2 ? t("annot.missedGain.double", what, better) : t("annot.missedGain", what);
        } else {
            text = change;
        }
        int symbol = grade == 2 ? 4 : grade == 1 ? 2 : 6;
        String intro = grade == 0 ? t("annot.precise.intro") : t("annot.better.intro");
        return new Note(ply, symbol, grade > 0 ? played.symbol(white) : 0, text, shown(good, best), intro, best.symbol(white));
    }

    /** What a move did to the standing of the one who played it, in words; null if the standing is the same in kind. */
    private static String standingChange(int from, int to) {
        if (to >= from) {
            return null;
        }
        return switch (from) {
            case 2 -> switch (to) {
                case 1 -> t("annot.win.toBetter");
                case 0 -> t("annot.win.toEqual");
                case -1 -> t("annot.win.toWorse");
                default -> t("annot.win.toLoss");
            };
            case 1 -> to == 0 ? t("annot.better.toEqual") : to == -1 ? t("annot.better.toWorse") : t("annot.toLoss");
            case 0 -> to == -1 ? t("annot.equal.toWorse") : t("annot.toLoss");
            default -> t("annot.worse.toLoss");
        };
    }

    /** A best move that deserves a word: the only one that does its job, or a sacrifice. */
    private static Note good(int ply, Line game, Eval best, List<Integer> bestLine, Eval second) {
        Board before = game.boards().get(ply);
        boolean white = before.whiteToMove();
        int move = bestLine.get(0);
        if (best.mateFor > 0 && best.mate <= 1) {
            return null; // a mate in one needs no praise
        }
        String text = null;
        Playout line = new Playout(before, bestLine);
        // a sacrifice: the answer takes more than the move took, and the material does not come back at once
        boolean mates = best.mateFor > 0 && line.moves.size() == 2 * best.mate - 1; // the line runs to the mate
        if (line.moves.size() >= 2 && second != null && best.standing() >= 0 && best.win() - second.win() >= 3
                && line.captures(1) && line.balanceAt(2, white) <= -2
                && (line.moves.size() >= 4 ? line.balanceAt(4, white) <= -2 : mates)) {
            int[] given = line.lostAt(2, white), taken = line.lostAt(2, !white);
            text = t("annot.sacrifice", what(given, taken, true));
        }
        int now = best.standing(), otherwise = second == null ? now : second.standing();
        // not the only move if another one wins as well, or if all lose
        if (second != null && best.win() - second.win() >= ONLY_MOVE && !(now == otherwise && Math.abs(now) == 2)
                && !obvious(game, ply, move)) {
            String only = now == 2 && otherwise < 2 ? t("annot.only.win")
                    : now == 0 && otherwise < 0 ? t("annot.only.hold")
                    : now == 1 ? t("annot.only.advantage")
                    : now < 0 ? t("annot.only.defence") : t("annot.only");
            text = text == null ? only : text + " " + only;
        }
        return text == null ? null : new Note(ply, 1, 0, text, List.of(), null, 0);
    }

    /** Whether anybody would play the move without thinking: taking back, or taking what is free. */
    private static boolean obvious(Line game, int ply, int move) {
        Board before = game.boards().get(ply);
        int[] legal = new int[Board.MAX_MOVES];
        if (before.legalMoves(legal) < 3) {
            return true;
        }
        int to = Move.to(move), target = before.pieceAt(to), mover = before.pieceAt(Move.from(move));
        if (target == 0 || before.isCastling(move)) {
            return false;
        }
        if (ply > 0 && Move.to(game.moves().get(ply - 1)) == to && pieces(game.boards().get(ply - 1)) > pieces(before)) {
            return true; // taking back
        }
        return VALUE[target & 7] >= VALUE[mover & 7] || !defended(before, to); // an even trade, or more
    }

    /** A move that still wins, played where a short mate was there: no mark, just the mate as a variation. */
    private static Note fasterMate(int ply, Board before, Eval best, List<Integer> bestLine, Eval played) {
        if (best.mateFor <= 0 || best.mate > 4 || (played.mateFor > 0 && played.mate <= best.mate + 1)) {
            return null;
        }
        return new Note(ply, 0, 0, null, shown(new Playout(before, bestLine), best), t("annot.mate.intro", best.mate), 0);
    }

    /** How much of a better line goes into the game: a few moves, to the end of an exchange; a short mate to its end. */
    private static List<Integer> shown(Playout line, Eval eval) {
        int n = line.moves.size();
        if (eval.mateFor > 0 && eval.mate <= 5) {
            return line.moves.subList(0, Math.min(n, 2 * eval.mate - 1));
        }
        return line.moves.subList(0, line.quiet(Math.min(n, 5), 9));
    }

    // --- writing the notes into the game ---

    /** Writes the notes into the game. What the game holds stays: a comment gets the note's text after its own. */
    public static void apply(GameTree tree, Result result) {
        List<MoveNode> nodes = new ArrayList<>();
        for (MoveNode n = tree.root().next(); n != null; n = n.next()) {
            nodes.add(n);
        }
        if (nodes.isEmpty()) {
            return;
        }
        for (Note note : result.notes()) {
            MoveNode node = nodes.get(note.ply());
            if (note.symbol() != 0) {
                tree.setSymbol(node, note.symbol());
            }
            if (note.evaluation() != 0) {
                tree.addNag(node, note.evaluation());
            }
            // a note that is there already, from an earlier run, is not written twice; an evaluation of an earlier run gives way
            String text = note.score() == null ? node.comment() : withoutScore(node.comment());
            if (note.comment() != null && (text == null || !text.contains(note.comment()))) {
                text = join(text, note.comment());
            }
            if (note.score() != null) {
                text = text == null ? note.score() : note.score() + " " + text;
            }
            if (!java.util.Objects.equals(text, node.comment())) {
                tree.setComments(node, node.commentBefore(), text);
            }
            MoveNode at = node.parent(), first = null;
            for (int move : note.line()) {
                at = tree.play(at, move);
                if (first == null) {
                    first = at;
                }
            }
            if (first != null) {
                if (note.lineIntro() != null && first.commentBefore() == null) {
                    tree.setComments(first, note.lineIntro(), first.comment());
                }
                if (note.lineEvaluation() != 0) {
                    tree.addNag(at, note.lineEvaluation());
                }
                if (note.lineScore() != null) {
                    String rest = withoutScore(at.comment());
                    tree.setComments(at, at.commentBefore(), rest == null ? note.lineScore() : note.lineScore() + " " + rest);
                }
            }
        }
        MoveNode last = nodes.get(nodes.size() - 1);
        // the note at the end replaces that of an earlier run: it begins with the same word
        String kept = last.comment();
        int colon = result.summary().indexOf(':');
        int earlier = kept == null || colon < 0 ? -1 : kept.indexOf(result.summary().substring(0, colon + 1));
        if (earlier >= 0) {
            kept = kept.substring(0, earlier).trim();
        }
        tree.setComments(last, last.commentBefore(), join(kept, result.summary()));
    }

    /** A comment without the evaluation in numbers it begins with, as an earlier run wrote it; null if nothing else is in it. */
    private static String withoutScore(String comment) {
        if (comment == null) {
            return null;
        }
        String rest = comment.replaceFirst("^\\s*(?:[+-]\\d+\\.\\d\\d|#-?\\d*)(?:\\s+|$)", "");
        return rest.isBlank() ? null : rest;
    }

    private static String join(String a, String b) {
        return a == null || a.isBlank() ? b : a + " " + b;
    }

    // --- moves and material ---

    /** An engine's line as moves of ours, up to the first that cannot be played. */
    static List<Integer> moves(Board start, List<String> uci) {
        List<Integer> moves = new ArrayList<>(uci.size());
        Board b = start.copy();
        int[] legal = new int[Board.MAX_MOVES];
        for (String wanted : uci) {
            int n = b.legalMoves(legal), move = -1;
            for (int k = 0; k < n; k++) {
                if (Move.uci(legal[k]).equals(wanted)) {
                    move = legal[k];
                }
            }
            if (move < 0) {
                break;
            }
            moves.add(move);
            b.make(move);
        }
        return moves;
    }

    /** A move with its number, as in "24...Nxe4", in the letters of the application's language: it goes into a comment of the game. */
    private static String numbered(Board b, int move) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = b.legalMoves(legal);
        return b.fullmove() + (b.whiteToMove() ? "." : "...") + Texts.sanInLetters(San.format(b, move, legal, n));
    }

    private static int pieces(Board b) {
        int n = 0;
        for (int s = 0; s < 64; s++) {
            if (b.pieceAt(s) != 0) {
                n++;
            }
        }
        return n;
    }

    /** How many pieces of each kind a side has; the index is the kind. */
    private static int[] count(Board b, boolean white) {
        int[] counts = new int[7];
        for (int s = 0; s < 64; s++) {
            int p = b.pieceAt(s);
            if (p != 0 && ((p & Board.BLACK) == 0) == white) {
                counts[p & 7]++;
            }
        }
        return counts;
    }

    private static int material(Board b, boolean white) {
        int[] mine = count(b, white), theirs = count(b, !white);
        int sum = 0;
        for (int kind = 1; kind < 6; kind++) {
            sum += VALUE[kind] * (mine[kind] - theirs[kind]);
        }
        return sum;
    }

    /** A line played out on the board, to see what it does to the material. */
    private static final class Playout {
        final List<Board> boards = new ArrayList<>();
        final List<Integer> moves;
        /** The position at which the material is counted: a few moves on, when nothing is left to be taken back. */
        private final int end;

        Playout(Board start, List<Integer> line) {
            moves = line;
            Board b = start.copy();
            boards.add(b);
            for (int move : line) {
                b = b.copy();
                b.make(move);
                boards.add(b);
            }
            end = quiet(Math.min(line.size(), 8), 16);
        }

        /** Whether the move with that index takes something. */
        boolean captures(int index) {
            return pieces(boards.get(index + 1)) < pieces(boards.get(index));
        }

        /** The number of moves from {@code from} on at which the line is quiet: the next move does not take; at most {@code limit}. */
        int quiet(int from, int limit) {
            int n = from;
            while (n < moves.size() && n < limit && captures(n)) {
                n++;
            }
            return n;
        }

        /** What the line does to the material of the side, in pawns: above zero if it wins some. */
        int balance(boolean white) {
            return balanceAt(end, white);
        }

        int balanceAt(int moves, boolean white) {
            return material(boards.get(moves), white) - material(boards.get(0), white);
        }

        /** The pieces the side is short of at the end of the line, by kind; below zero for pieces it gained by promoting. */
        int[] lost(boolean white) {
            return lostAt(end, white);
        }

        int[] lostAt(int moves, boolean white) {
            int[] before = count(boards.get(0), white), after = count(boards.get(moves), white);
            for (int kind = 0; kind < 7; kind++) {
                before[kind] -= after[kind];
            }
            return before;
        }
    }

    /**
     * What a side lost, in words: "a knight", "the exchange", "a pawn".
     *
     * @param lost     the pieces the side is short of, by kind
     * @param taken    the pieces it took from the other side
     * @param genitive the form after "the win of" rather than the one after "loses" - they differ in Czech
     */
    private static String what(int[] lost, int[] taken, boolean genitive) {
        int[] net = new int[7];
        int value = 0;
        for (int kind = 1; kind < 6; kind++) {
            net[kind] = lost[kind] - taken[kind];
            value += VALUE[kind] * net[kind];
        }
        // a knight for a bishop is an even trade
        while (net[Board.KNIGHT] > 0 && net[Board.BISHOP] < 0) {
            net[Board.KNIGHT]--;
            net[Board.BISHOP]++;
        }
        while (net[Board.BISHOP] > 0 && net[Board.KNIGHT] < 0) {
            net[Board.BISHOP]--;
            net[Board.KNIGHT]++;
        }
        int kinds = 0, only = 0;
        for (int kind = 1; kind < 6; kind++) {
            if (net[kind] != 0) {
                kinds++;
                only = kind;
            }
        }
        if (kinds == 1 && net[only] == 1) {
            return switch (only) {
                case Board.PAWN -> genitive ? t("annot.gen.pawn") : t("annot.acc.pawn");
                case Board.KNIGHT -> genitive ? t("annot.gen.knight") : t("annot.acc.knight");
                case Board.BISHOP -> genitive ? t("annot.gen.bishop") : t("annot.acc.bishop");
                case Board.ROOK -> genitive ? t("annot.gen.rook") : t("annot.acc.rook");
                default -> genitive ? t("annot.gen.queen") : t("annot.acc.queen");
            };
        }
        if (kinds == 2 && net[Board.ROOK] == 1 && net[Board.KNIGHT] + net[Board.BISHOP] == -1) {
            return genitive ? t("annot.gen.exchange") : t("annot.acc.exchange");
        }
        if (kinds == 2 && net[Board.KNIGHT] + net[Board.BISHOP] == 1 && net[Board.PAWN] < 0 && net[Board.PAWN] >= -2) {
            return net[Board.PAWN] == -1 ? (genitive ? t("annot.gen.pieceForPawn") : t("annot.acc.pieceForPawn"))
                    : genitive ? t("annot.gen.pieceForTwo") : t("annot.acc.pieceForTwo");
        }
        if (kinds == 1 && only == Board.PAWN && net[only] == 2) {
            return genitive ? t("annot.gen.twoPawns") : t("annot.acc.twoPawns");
        }
        return amount(value, genitive);
    }

    /** A loss known only by its size, in words. */
    private static String amount(int pawns, boolean genitive) {
        return switch (pawns) {
            case 1 -> genitive ? t("annot.gen.pawn") : t("annot.acc.pawn");
            case 3 -> genitive ? t("annot.gen.piece") : t("annot.acc.piece");
            default -> genitive ? t("annot.gen.material") : t("annot.acc.material");
        };
    }

    // --- who attacks what ---

    /**
     * Whether the move attacks two things at once that cannot both be saved: 1 for a fork (by a
     * knight or a pawn), 2 for a double attack by another piece, 0 for neither.
     */
    private static int fork(Board before, int move) {
        if (before.isCastling(move)) {
            return 0;
        }
        Board b = before.copy();
        b.make(move);
        int at = Move.to(move), piece = b.pieceAt(at), kind = piece & 7;
        if (piece == 0 || kind == Board.KING) {
            return 0;
        }
        int targets = 0;
        for (int s = 0; s < 64; s++) {
            int p = b.pieceAt(s);
            if (p == 0 || (p & Board.BLACK) == (piece & Board.BLACK) || !attacks(b, at, s)) {
                continue;
            }
            int target = p & 7;
            if (target == Board.KING || VALUE[target] > VALUE[kind] || (target != Board.PAWN && !defended(b, s))) {
                targets++;
            }
        }
        return targets < 2 ? 0 : kind == Board.KNIGHT || kind == Board.PAWN ? 1 : 2;
    }

    /** Whether the piece on the square is covered by another of its side. */
    private static boolean defended(Board b, int square) {
        int piece = b.pieceAt(square);
        for (int s = 0; s < 64; s++) {
            int p = b.pieceAt(s);
            if (s != square && p != 0 && (p & Board.BLACK) == (piece & Board.BLACK) && attacks(b, s, square)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the piece on {@code from} attacks the square {@code to}. */
    private static boolean attacks(Board b, int from, int to) {
        int piece = b.pieceAt(from);
        int df = (to & 7) - (from & 7), dr = (to >> 3) - (from >> 3);
        int far = Math.max(Math.abs(df), Math.abs(dr));
        boolean straight = (df == 0) != (dr == 0), diagonal = df != 0 && Math.abs(df) == Math.abs(dr);
        return switch (piece & 7) {
            case Board.PAWN -> Math.abs(df) == 1 && dr == ((piece & Board.BLACK) == 0 ? 1 : -1);
            case Board.KNIGHT -> Math.abs(df) * Math.abs(dr) == 2;
            case Board.KING -> far == 1;
            case Board.BISHOP -> diagonal && free(b, from, to);
            case Board.ROOK -> straight && free(b, from, to);
            case Board.QUEEN -> (straight || diagonal) && free(b, from, to);
            default -> false;
        };
    }

    /** Whether nothing stands between two squares of one line. */
    private static boolean free(Board b, int from, int to) {
        int step = Integer.signum((to & 7) - (from & 7)) + 8 * Integer.signum((to >> 3) - (from >> 3));
        for (int s = from + step; s != to; s += step) {
            if (b.pieceAt(s) != 0) {
                return false;
            }
        }
        return true;
    }
}
