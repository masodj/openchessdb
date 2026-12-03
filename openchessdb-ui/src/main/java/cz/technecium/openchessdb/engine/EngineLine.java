package cz.technecium.openchessdb.engine;

import java.util.List;

/**
 * One line of analysis as reported by an engine.
 *
 * @param rank   1 for the best line, 2 for the second best, ... (UCI "multipv")
 * @param depth  search depth in half-moves
 * @param cp     evaluation in centipawns from the point of view of the side to move; null if a mate was found
 * @param mate   moves until mate, positive if the side to move mates, negative if it gets mated; null otherwise
 * @param moves  the line in coordinate notation ("e2e4", "e7e8q"), starting from the analysed position
 * @param nodes  positions searched so far
 * @param nps    positions per second
 */
public record EngineLine(int rank, int depth, Integer cp, Integer mate, List<String> moves, long nodes, long nps) {}
