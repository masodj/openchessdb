package cz.technecium.openchessdb.db;

import java.util.List;

/**
 * Outcome of a PGN import.
 *
 * @param imported                      games added to the database
 * @param rejected                      games skipped because they could not be stored (illegal move in the
 *                                      main line, bad FEN)
 * @param gamesWithTruncatedVariations  imported games in which a variation was cut short at a move that is
 *                                      not legal (annotators' null moves, typos); the rest of the game is intact
 * @param errors                        why the first few rejected games were rejected, with their line in the file
 */
public record ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors) {}
