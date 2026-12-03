package cz.technecium.openchessdb.db;

/** Column to order a {@link GameList} by. */
public enum SortBy {
    ID, DATE, WHITE, BLACK, EVENT, RESULT, ECO, WHITE_ELO, BLACK_ELO, PLY_COUNT,
    /** By round and, within a round, by the number after the dot: 1.1, 1.2, 2.1, 2.2, 10.1. Unknown rounds come first. */
    ROUND
}
