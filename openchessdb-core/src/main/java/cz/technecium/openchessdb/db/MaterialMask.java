package cz.technecium.openchessdb.db;

import cz.technecium.openchessdb.db.chess.Board;
import java.util.ArrayList;
import java.util.List;

/**
 * What a mask of material and pattern asks of a position; {@link GamePattern} describes how it is
 * written. A mask is read once and then asked of each position of each game, so everything about
 * squares is turned into sets of squares - a bit a square, a1 the lowest - when it is read.
 */
final class MaterialMask {
    /**
     * The letters of the pieces as the mask is read here: queen, rook, bishop, knight, pawn, the bishops
     * on light and on dark squares, a minor piece, the king and any piece.
     */
    static final String LETTERS = "QRBNPLDMKA";
    private static final int QUEEN = 0, ROOK = 1, BISHOP = 2, KNIGHT = 3, PAWN = 4, LIGHT_BISHOP = 5, DARK_BISHOP = 6, MINOR = 7,
            KING = 8, ANY = 9;
    private static final long LIGHT = 0x55AA55AA55AA55AAL, ALL = -1L;
    private static final long EDGE_RANKS = 0xFF000000000000FFL;

    /**
     * A number of pieces asked for.
     *
     * @param side  0 for White's pieces, 1 for Black's
     * @param piece the place of its letter in {@link #LETTERS}
     * @param more  whether the number is how many more of them the side has than the other
     * @param zone  the squares the pieces are counted on, and those seen from the other side of the board
     */
    private record Count(int side, int piece, boolean more, int least, int most, long zone, long zoneMirrored) {
    }

    /** In an instance of a pattern: where the squares of White's pieces of a kind begin, of Black's, and the rest. */
    private static final int WHITE = 0, BLACK = 7, EMPTY = 14, SETS = 15;
    /** In an instance, after the six kinds of a side's pieces - at {@link Board#PAWN} - 1 and so on: any piece, a minor piece. */
    private static final int ANY_OF_SIDE = 6;
    private static final int MINOR_WHITE = SETS, MINOR_BLACK = SETS + 1;

    /**
     * A pattern - pieces on squares, numbers of pieces in zones, or both - at each place it may be found at.
     * A position is not asked about every place: one kind of piece the pattern needs is its key, and only
     * the places that have such a piece of the position where they need one are looked at.
     *
     * @param sets       which pieces on squares the pattern asks about - White's of a kind, Black's, none, a minor
     *                   piece - the ones a position seldom has on the right squares first; none if it has only numbers
     * @param places     for each place the pattern may be shifted to, and for each of the sets, the squares that
     *                   have to hold such pieces there
     * @param counts     for each place, the numbers of pieces asked for, with their zones where they are there
     * @param key        which of the numbers is the key; -1 if the first of the sets is, or if there is no key
     * @param candidates for each square, the places - a bit each - that need a piece of the key's kind on it or
     *                   in a zone it is in; null without a key, when every place is looked at
     */
    private record Pattern(int[] sets, long[][] places, Count[][] counts, int key, long[] candidates) {
        /** @param mirrored whether the pattern is the one looked for from the other side of the board */
        static Pattern of(long[][] instances, Count[][] counts, boolean mirrored) {
            int[] sets = java.util.stream.IntStream.range(0, SETS + 2).filter(set -> instances[0][set] != 0).boxed()
                    .sorted(java.util.Comparator.comparingInt(Pattern::cost)).mapToInt(Integer::intValue).toArray();
            long[][] places = new long[instances.length][sets.length];
            for (int i = 0; i < instances.length; i++) {
                for (int k = 0; k < sets.length; k++) {
                    places[i][k] = instances[i][sets[k]];
                }
            }
            // a set of nothing or of any piece is no key: nearly every square has it
            boolean bySet = sets.length > 0 && cost(sets[0]) < 2;
            int key = -1;
            for (int k = 0; !bySet && key < 0 && k < counts[0].length; k++) {
                Count c = counts[0][k];
                if (c.least > 0 && !c.more && c.zone != ALL && c.piece != ANY) {
                    key = k;
                }
            }
            long[] candidates = null;
            if (bySet || key >= 0) {
                candidates = new long[64];
                for (int i = 0; i < instances.length; i++) {
                    long zone = bySet ? places[i][0] : mirrored ? counts[i][key].zoneMirrored : counts[i][key].zone;
                    for (; zone != 0; zone &= zone - 1) {
                        candidates[Long.numberOfTrailingZeros(zone)] |= 1L << i;
                    }
                }
            }
            return new Pattern(sets, places, counts, key, candidates);
        }

        /** The king is on one square, so it tells the most; any piece and no piece tell the least and take the longest. */
        private static int cost(int set) {
            return set == WHITE + Board.KING - 1 || set == BLACK + Board.KING - 1 ? 0
                    : set == WHITE + ANY_OF_SIDE || set == BLACK + ANY_OF_SIDE || set == EMPTY ? 2 : 1;
        }

        boolean on(Board board, boolean mirrored) {
            long first = sets.length == 0 ? 0 : squares(board, sets[0]);
            long look; // the places to look at, a bit each
            if (candidates == null) {
                look = places.length == 64 ? -1L : (1L << places.length) - 1;
            } else {
                Count c = key < 0 ? null : counts[0][key];
                long pieces = c == null ? first : pieces(board, c.side == 0 != mirrored, c.piece, mirrored);
                look = 0;
                for (; pieces != 0; pieces &= pieces - 1) {
                    look |= candidates[Long.numberOfTrailingZeros(pieces)];
                }
            }
            long[] has = null; // of the other sets, once a place has the first one right
            for (; look != 0; look &= look - 1) {
                int i = Long.numberOfTrailingZeros(look);
                long[] place = places[i];
                boolean found = true;
                if (sets.length > 0) {
                    if ((first & place[0]) != place[0]) {
                        continue;
                    }
                    if (has == null) {
                        has = new long[sets.length];
                        for (int k = 1; k < sets.length; k++) {
                            has[k] = squares(board, sets[k]);
                        }
                    }
                    for (int k = 1; k < sets.length && found; k++) {
                        found = (has[k] & place[k]) == place[k];
                    }
                }
                for (int k = 0; k < counts[i].length && found; k++) {
                    found = holds(counts[i][k], board, mirrored);
                }
                if (found) {
                    return true;
                }
            }
            return false;
        }

        private static long squares(Board board, int set) {
            if (set == EMPTY) {
                return ~(squares(board, WHITE + ANY_OF_SIDE) | squares(board, BLACK + ANY_OF_SIDE));
            } else if (set == MINOR_WHITE || set == MINOR_BLACK) {
                return board.pieces(Board.BISHOP, set == MINOR_WHITE) | board.pieces(Board.KNIGHT, set == MINOR_WHITE);
            }
            boolean white = set < BLACK;
            int kind = set - (white ? WHITE : BLACK) + 1;
            if (kind <= Board.KING) {
                return board.pieces(kind, white);
            }
            return board.pieces(Board.PAWN, white) | board.pieces(Board.KNIGHT, white) | board.pieces(Board.BISHOP, white)
                    | board.pieces(Board.ROOK, white) | board.pieces(Board.QUEEN, white) | board.pieces(Board.KING, white);
        }
    }

    private final Count[] counts;
    /** Each side has one bishop, and the two stand on squares of different colours. */
    private final boolean opposite;
    /** The patterns of pieces on squares, and the same seen from the other side of the board. */
    private final Pattern[] patterns, patternsMirrored;

    /** The kinds of pieces the mask asks about, a bit each at {@link Board#PAWN} and so on: where the others stand does not matter to it. */
    private final int kinds;

    private MaterialMask(Count[] counts, boolean opposite, Pattern[] patterns, Pattern[] patternsMirrored) {
        this.counts = counts;
        this.opposite = opposite;
        this.patterns = patterns;
        this.patternsMirrored = patternsMirrored;
        int kinds = opposite ? 1 << Board.BISHOP : 0;
        for (Count c : counts) {
            kinds |= kindsOf(c.piece);
        }
        for (Pattern pattern : patterns) {
            for (int set : pattern.sets) {
                int ofSide = set < BLACK ? set - WHITE : set - BLACK;
                kinds |= set == MINOR_WHITE || set == MINOR_BLACK ? kindsOf(MINOR) : set == EMPTY || ofSide == ANY_OF_SIDE ? kindsOf(ANY)
                        : 1 << ofSide + 1;
            }
            for (Count c : pattern.counts[0]) {
                kinds |= kindsOf(c.piece);
            }
        }
        this.kinds = kinds;
    }

    private static int kindsOf(int piece) {
        return switch (piece) {
            case QUEEN -> 1 << Board.QUEEN;
            case ROOK -> 1 << Board.ROOK;
            case BISHOP, LIGHT_BISHOP, DARK_BISHOP -> 1 << Board.BISHOP;
            case KNIGHT -> 1 << Board.KNIGHT;
            case PAWN -> 1 << Board.PAWN;
            case MINOR -> 1 << Board.BISHOP | 1 << Board.KNIGHT;
            case KING -> 1 << Board.KING;
            default -> 0x7E;
        };
    }

    /** What {@link #changed} remembers of a position. */
    long[] seen() {
        return new long[2 * (Board.KING + 1)];
    }

    /**
     * Whether the pieces the mask asks about stand otherwise than when this was last asked with the same
     * {@code seen}, which then remembers how they stand now. If not, the mask holds or does not as it did.
     */
    boolean changed(Board board, long[] seen) {
        boolean changed = false;
        for (int kind = Board.PAWN; kind <= Board.KING; kind++) {
            if ((kinds & 1 << kind) != 0) {
                long white = board.pieces(kind, true), black = board.pieces(kind, false);
                changed |= white != seen[2 * kind] || black != seen[2 * kind + 1];
                seen[2 * kind] = white;
                seen[2 * kind + 1] = black;
            }
        }
        return changed;
    }

    /** @throws IllegalArgumentException with the part of the mask that cannot be read as its message */
    static MaterialMask of(String mask) {
        Reader reader = new Reader(mask, LETTERS, true);
        reader.read();
        Pattern[] patterns = new Pattern[reader.patterns.size()], mirrored = new Pattern[patterns.length];
        for (int p = 0; p < patterns.length; p++) {
            Reader.Shifted shifted = reader.patterns.get(p);
            patterns[p] = Pattern.of(shifted.instances, shifted.counts, false);
            mirrored[p] = Pattern.of(java.util.Arrays.stream(shifted.instances).map(MaterialMask::mirrored).toArray(long[][]::new),
                    shifted.counts, true);
        }
        return new MaterialMask(reader.counts.toArray(Count[]::new), reader.opposite, patterns, mirrored);
    }

    /**
     * A mask with other letters for the pieces: only the letters that stand for pieces are changed, not
     * those of files or of the shifts of a pattern. What cannot be read is left as it is, from there on.
     *
     * @param from   the letters the mask is written with, in the order of {@link #LETTERS}
     * @param to     the letters to write it with
     * @param strict whether a letter that is no piece of {@code from} is refused
     * @throws IllegalArgumentException if strict, at such a letter; its message is the mask from there
     */
    static String relettered(String mask, String from, String to, boolean strict) {
        Reader reader = new Reader(mask, from, false);
        try {
            reader.read();
        } catch (UnknownLetter e) {
            if (strict) {
                throw e;
            }
        } catch (IllegalArgumentException e) {
            // the rest stays as it is, and whoever reads the mask says what is wrong with it
        }
        StringBuilder sb = new StringBuilder(mask);
        for (int at : reader.letters) {
            char c = sb.charAt(at);
            char other = to.charAt(from.indexOf(Character.toUpperCase(c)));
            sb.setCharAt(at, Character.isUpperCase(c) ? other : Character.toLowerCase(other));
        }
        return sb.toString();
    }

    /** A letter where a piece is expected that is none. */
    private static final class UnknownLetter extends IllegalArgumentException {
        UnknownLetter(String rest) {
            super(rest);
        }
    }

    /** How many plies the mask has to hold on end: a pattern of pieces on squares counts the moment it is there. */
    int lasting() {
        return java.util.Arrays.stream(patterns).anyMatch(pattern -> pattern.sets.length > 0) ? 0 : GamePattern.ENDGAME_LASTING;
    }

    /** Whether the board has what the mask asks for - or, mirrored, has it seen from the other side, with the colours changed. */
    boolean on(Board board, boolean mirrored) {
        for (Count c : counts) {
            if (!holds(c, board, mirrored)) {
                return false;
            }
        }
        if (opposite) {
            long mine = board.pieces(Board.BISHOP, true), other = board.pieces(Board.BISHOP, false);
            if (Long.bitCount(mine) != 1 || Long.bitCount(other) != 1 || ((mine & LIGHT) != 0) == ((other & LIGHT) != 0)) {
                return false;
            }
        }
        for (Pattern pattern : mirrored ? patternsMirrored : patterns) {
            if (!pattern.on(board, mirrored)) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(Count c, Board board, boolean mirrored) {
        boolean white = c.side == 0 != mirrored;
        long zone = mirrored ? c.zoneMirrored : c.zone;
        int count = count(board, white, c.piece, zone, mirrored);
        if (c.more) {
            count -= count(board, !white, c.piece, zone, mirrored);
        }
        return count >= c.least && count <= c.most;
    }

    private static int count(Board board, boolean white, int piece, long zone, boolean mirrored) {
        return Long.bitCount(pieces(board, white, piece, mirrored) & zone);
    }

    /** The squares of a side's pieces of a kind of {@link #LETTERS}. */
    private static long pieces(Board board, boolean white, int piece, boolean mirrored) {
        return switch (piece) {
            case QUEEN -> board.pieces(Board.QUEEN, white);
            case ROOK -> board.pieces(Board.ROOK, white);
            case BISHOP -> board.pieces(Board.BISHOP, white);
            case KNIGHT -> board.pieces(Board.KNIGHT, white);
            case PAWN -> board.pieces(Board.PAWN, white);
            // seen from the other side of the board, a light square is a dark one
            case LIGHT_BISHOP -> board.pieces(Board.BISHOP, white) & (mirrored ? ~LIGHT : LIGHT);
            case DARK_BISHOP -> board.pieces(Board.BISHOP, white) & (mirrored ? LIGHT : ~LIGHT);
            case MINOR -> board.pieces(Board.BISHOP, white) | board.pieces(Board.KNIGHT, white);
            case KING -> board.pieces(Board.KING, white);
            default -> board.pieces(Board.PAWN, white) | board.pieces(Board.KNIGHT, white) | board.pieces(Board.BISHOP, white)
                    | board.pieces(Board.ROOK, white) | board.pieces(Board.QUEEN, white) | board.pieces(Board.KING, white);
        };
    }

    /** Squares seen from the other side of the board: the first rank is the eighth. */
    private static long flipped(long squares) {
        return Long.reverseBytes(squares);
    }

    /** A place of a pattern seen from the other side of the board, the colours of its pieces changed. */
    private static long[] mirrored(long[] instance) {
        long[] m = new long[instance.length];
        for (int set = 0; set < BLACK; set++) {
            m[BLACK + set] = flipped(instance[WHITE + set]);
            m[WHITE + set] = flipped(instance[BLACK + set]);
        }
        m[EMPTY] = flipped(instance[EMPTY]);
        m[MINOR_WHITE] = flipped(instance[MINOR_BLACK]);
        m[MINOR_BLACK] = flipped(instance[MINOR_WHITE]);
        return m;
    }

    /** Reads a mask from left to right; see {@link GamePattern} for how one is written. */
    private static final class Reader {
        private final String mask, alphabet;
        /** Whether what is read has to make sense as well - not only to be told letters of pieces from other letters. */
        private final boolean whole;
        private int at;
        /** Where the letters that stand for pieces are. */
        final List<Integer> letters = new ArrayList<>();
        final List<Count> counts = new ArrayList<>();
        final List<Shifted> patterns = new ArrayList<>();
        boolean opposite;
        /** The pieces on squares written outside braces: together a pattern that is not shifted. {set, square} each. */
        private final List<int[]> loose = new ArrayList<>();

        /** A pattern at each place it may be shifted to: the squares of its pieces there, and its numbers with their zones there. */
        record Shifted(long[][] instances, Count[][] counts) {
        }

        Reader(String mask, String alphabet, boolean whole) {
            this.mask = mask;
            this.alphabet = alphabet;
            this.whole = whole;
        }

        void read() {
            while (at < mask.length()) {
                char c = mask.charAt(at);
                if (Character.isWhitespace(c) || c == ',' || c == ';') {
                    at++;
                } else if (c == '{') {
                    group();
                } else if (c == 'O') {
                    opposite = true;
                    at++;
                } else if (isFile(at + 1) && isRank(at + 2) && (c == '_' || Character.isLetter(c))) {
                    loose.add(placement());
                } else if (Character.isLetter(c)) {
                    counts.add(count(counts));
                } else {
                    throw new IllegalArgumentException(rest(at));
                }
            }
            if (!loose.isEmpty()) {
                patterns.add(instances(loose, List.of(), false, false, rest(0)));
            }
        }

        private String rest(int from) {
            return mask.substring(from).trim();
        }

        private boolean isFile(int i) {
            return i < mask.length() && mask.charAt(i) >= 'a' && mask.charAt(i) <= 'h';
        }

        private boolean isRank(int i) {
            return i < mask.length() && mask.charAt(i) >= '1' && mask.charAt(i) <= '8';
        }

        private boolean isDigit(int i) {
            return i < mask.length() && mask.charAt(i) >= '0' && mask.charAt(i) <= '9';
        }

        /** The piece of the letter at the place read: its place in {@link #LETTERS}; the letter is one of a piece from now on. */
        private int piece() {
            int piece = alphabet.indexOf(Character.toUpperCase(mask.charAt(at)));
            if (piece < 0) {
                throw new UnknownLetter(rest(at));
            }
            letters.add(at);
            return piece;
        }

        /**
         * A number of pieces: the letter, {@code +} for how many more than the other side, one or two digits, a zone.
         *
         * @param beside the numbers it stands with, of which it may not repeat one
         */
        private Count count(List<Count> beside) {
            int start = at;
            int side = Character.isUpperCase(mask.charAt(at)) ? 0 : 1, piece = piece();
            at++;
            boolean more = at < mask.length() && mask.charAt(at) == '+';
            if (more) {
                at++;
            }
            if (!isDigit(at)) {
                throw new IllegalArgumentException(rest(start));
            }
            int least = mask.charAt(at++) - '0', most = isDigit(at) ? mask.charAt(at++) - '0' : least;
            long zone = ALL;
            if (at < mask.length() && mask.charAt(at) == ':') {
                at++;
                zone = zone(start);
            }
            if (whole) {
                long squares = zone;
                if (least > most || beside.stream().anyMatch(c -> c.side == side && c.piece == piece && c.more == more && c.zone == squares)) {
                    throw new IllegalArgumentException(mask.substring(start, at));
                }
            }
            return new Count(side, piece, more, least, most, zone, flipped(zone));
        }

        /**
         * The squares of a zone: squares, rectangles and lines, with commas between them. After a zone a comma
         * is never the end of the condition, as it may be elsewhere: what follows it has to be a part of the zone.
         */
        private long zone(int start) {
            long squares = 0;
            do {
                if (!isFile(at)) {
                    throw new IllegalArgumentException(rest(start));
                }
                int file = mask.charAt(at++) - 'a', toFile = file;
                if (at < mask.length() && mask.charAt(at) == '-' && isFile(at + 1)) { // files: c-f2, c-f2-3
                    toFile = mask.charAt(at + 1) - 'a';
                    at += 2;
                }
                if (!isRank(at)) {
                    throw new IllegalArgumentException(rest(start));
                }
                int rank = mask.charAt(at++) - '1', toRank = rank;
                boolean line = false;
                if (at < mask.length() && mask.charAt(at) == '-' && isRank(at + 1)) { // ranks: f2-7
                    toRank = mask.charAt(at + 1) - '1';
                    at += 2;
                } else if (toFile == file && at < mask.length() && mask.charAt(at) == '-' && isFile(at + 1) && isRank(at + 2)) {
                    toFile = mask.charAt(at + 1) - 'a'; // from a square to a square: a2-c4
                    toRank = mask.charAt(at + 2) - '1';
                    at += 3;
                    line = true;
                }
                int files = Math.abs(toFile - file), ranks = Math.abs(toRank - rank);
                if (line && files != 0 && ranks != 0) {
                    if (files != ranks) {
                        throw new IllegalArgumentException(rest(start)); // neither a file, a rank nor a diagonal
                    }
                    for (int i = 0; i <= files; i++) {
                        squares |= 1L << (rank + i * Integer.signum(toRank - rank)) * 8 + file + i * Integer.signum(toFile - file);
                    }
                } else {
                    for (int f = Math.min(file, toFile); f <= Math.max(file, toFile); f++) {
                        for (int r = Math.min(rank, toRank); r <= Math.max(rank, toRank); r++) {
                            squares |= 1L << r * 8 + f;
                        }
                    }
                }
                // a comma after a part of a zone goes on with the zone, whatever follows: conditions have spaces between them
                if (at >= mask.length() || mask.charAt(at) != ',') {
                    return squares;
                }
                at++;
                while (at < mask.length() && Character.isWhitespace(mask.charAt(at))) {
                    at++;
                }
            } while (true);
        }

        /** A piece on a square, or {@code _} for a square with nothing on it: which squares it asks for, and the square. */
        private int[] placement() {
            int start = at, set;
            char c = mask.charAt(at);
            if (c == '_') {
                set = EMPTY;
            } else {
                int side = Character.isUpperCase(c) ? WHITE : BLACK;
                set = switch (piece()) {
                    case QUEEN -> side + Board.QUEEN - 1;
                    case ROOK -> side + Board.ROOK - 1;
                    case BISHOP -> side + Board.BISHOP - 1;
                    case KNIGHT -> side + Board.KNIGHT - 1;
                    case PAWN -> side + Board.PAWN - 1;
                    case KING -> side + Board.KING - 1;
                    case ANY -> side + ANY_OF_SIDE;
                    case MINOR -> side == WHITE ? MINOR_WHITE : MINOR_BLACK;
                    default -> {
                        if (whole) {
                            throw new IllegalArgumentException(rest(start)); // a bishop is on a square of one colour anyway
                        }
                        yield EMPTY;
                    }
                };
            }
            int square = (mask.charAt(at + 2) - '1') * 8 + mask.charAt(at + 1) - 'a';
            at += 3;
            return new int[] {set, square};
        }

        /**
         * Pieces on squares and numbers of pieces in zones, in braces, and after them H and V for where the whole
         * of them may be shifted.
         */
        private void group() {
            int start = at++;
            List<int[]> placed = new ArrayList<>();
            List<Count> counted = new ArrayList<>();
            while (true) {
                if (at >= mask.length()) {
                    throw new IllegalArgumentException(rest(start));
                }
                char c = mask.charAt(at);
                if (c == '}') {
                    at++;
                    break;
                } else if (Character.isWhitespace(c) || c == ',' || c == ';') {
                    at++;
                } else if (isFile(at + 1) && isRank(at + 2) && (c == '_' || Character.isLetter(c))) {
                    placed.add(placement());
                } else if (Character.isLetter(c) && c != 'O') {
                    counted.add(count(counted));
                } else {
                    throw new IllegalArgumentException(rest(at));
                }
            }
            // H and V are shifts only when they end there: "}V2" is a rook count in Czech
            int end = at;
            while (end < mask.length() && (mask.charAt(end) == 'H' || mask.charAt(end) == 'V')) {
                end++;
            }
            boolean ends = end == mask.length() || Character.isWhitespace(mask.charAt(end)) || ",;{".indexOf(mask.charAt(end)) >= 0;
            String shifts = ends ? mask.substring(at, end) : "";
            at += shifts.length();
            if (placed.isEmpty() && counted.isEmpty()) {
                throw new IllegalArgumentException(mask.substring(start, at));
            }
            patterns.add(instances(placed, counted, shifts.indexOf('H') >= 0, shifts.indexOf('V') >= 0, mask.substring(start, at)));
        }

        /**
         * The places a pattern may be found at: as it is written, and shifted along the ranks and the files
         * as far as it stays on the board. What has to stay is what asks for pieces: the pieces on squares and
         * the zones that have to hold some, or more than the other side. A zone that may be empty goes with
         * them and may run off the board, where it is cut - the files beside a pawn on the a-file are one file.
         * Without anything that asks for pieces, all the zones stay on the board. A pawn on the first or the
         * eighth rank is no place.
         *
         * @param written the pattern as the mask has it, for the message when it has no place at all
         */
        private Shifted instances(List<int[]> placed, List<Count> counted, boolean alongRanks, boolean alongFiles, String written) {
            long box = 0, zones = 0;
            for (int[] p : placed) {
                box |= 1L << p[1];
            }
            for (Count c : counted) {
                if (c.zone != ALL) {
                    zones |= c.zone;
                    if (c.least > 0 || c.more) {
                        box |= c.zone;
                    }
                }
            }
            if (box == 0) {
                box = zones;
            }
            int left = 7, right = 0, bottom = 7, top = 0;
            for (long squares = box; squares != 0; squares &= squares - 1) {
                int square = Long.numberOfTrailingZeros(squares);
                left = Math.min(left, square & 7);
                right = Math.max(right, square & 7);
                bottom = Math.min(bottom, square >> 3);
                top = Math.max(top, square >> 3);
            }
            alongRanks &= box != 0;
            alongFiles &= box != 0;
            List<long[]> instances = new ArrayList<>();
            List<Count[]> counts = new ArrayList<>();
            for (int files = alongRanks ? -left : 0; files <= (alongRanks ? 7 - right : 0); files++) {
                for (int ranks = alongFiles ? -bottom : 0; ranks <= (alongFiles ? 7 - top : 0); ranks++) {
                    long[] instance = new long[SETS + 2];
                    for (int[] p : placed) {
                        instance[p[0]] |= 1L << p[1] + ranks * 8 + files;
                    }
                    if (((instance[WHITE + Board.PAWN - 1] | instance[BLACK + Board.PAWN - 1]) & EDGE_RANKS) != 0) {
                        continue;
                    }
                    Count[] there = new Count[counted.size()];
                    for (int k = 0; k < there.length; k++) {
                        Count c = counted.get(k);
                        long zone = c.zone == ALL ? ALL : shifted(c.zone, files, ranks);
                        there[k] = new Count(c.side, c.piece, c.more, c.least, c.most, zone, flipped(zone));
                    }
                    instances.add(instance);
                    counts.add(there);
                }
            }
            if (whole && instances.isEmpty()) {
                throw new IllegalArgumentException(written);
            }
            return new Shifted(instances.toArray(long[][]::new), counts.toArray(Count[][]::new));
        }

        /** Squares moved so many files and ranks; those that leave the board are gone. */
        private static long shifted(long squares, int files, int ranks) {
            long there = 0;
            for (; squares != 0; squares &= squares - 1) {
                int square = Long.numberOfTrailingZeros(squares), file = (square & 7) + files, rank = (square >> 3) + ranks;
                if (file >= 0 && file < 8 && rank >= 0 && rank < 8) {
                    there |= 1L << rank * 8 + file;
                }
            }
            return there;
        }
    }
}
