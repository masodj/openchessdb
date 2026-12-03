package cz.technecium.openchessdb.db;

import java.util.List;

/**
 * A sequence of moves: the main line of a game or a variation.
 *
 * @param moves            never empty for a variation
 * @param trailingComment  comment that ends the line (after the last move's variations), or null
 */
public record GameLine(List<GameMove> moves, String trailingComment) {}
