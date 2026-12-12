package cz.technecium.openchessdb.analysis;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Texts;
import cz.technecium.openchessdb.analysis.PlayerMistakes.Mistakes;
import cz.technecium.openchessdb.analysis.PlayerMistakes.Moves;
import cz.technecium.openchessdb.analysis.PlayerProfile.Profile;
import cz.technecium.openchessdb.analysis.PlayerProfile.Score;
import java.util.List;
import java.util.Map;

/**
 * A player's profile as a page of HTML, of the plain kind the text components of Java show: in the
 * language of the application, with links of the form {@code games:1,2,3} at the numbers of
 * games, which the window showing the page turns into a list of those games.
 */
public final class ProfileReport {
    /** The start of the address of a link to games; the ids follow, separated by commas. */
    public static final String GAMES = "games:";

    /**
     * How the page looks: colours as {@code #rrggbb}.
     *
     * @param size the size of the letters in points
     */
    public record Style(String text, String background, String muted, String link, String font, int size) {
        /** Dark letters on white, for a file and for paper. */
        public static final Style PAPER = new Style("#1c1c1c", "#ffffff", "#6b6b6b", "#1a5fb4", "sans-serif", 11);
    }

    private static final String WON = "#5aa469", DRAWN = "#b5b5b5", LOST = "#d0605e";

    private ProfileReport() {}

    /**
     * @param mistakes what the engine found, or null if it was not asked
     * @param engine   the engine's name and how long it looked at a position, for the page; unused without mistakes
     */
    public static String html(Profile p, Mistakes mistakes, String engine, double seconds, Style style) {
        StringBuilder h = new StringBuilder();
        h.append("<html><head><title>")
                .append(esc(t("profile.title", String.join(", ", p.names())))).append("</title><style>")
                .append("body { font-family: ").append(style.font()).append("; font-size: ").append(style.size()).append("pt; color: ")
                .append(style.text()).append("; background-color: ").append(style.background()).append("; margin: 12px; }")
                .append("h1 { font-size: ").append(style.size() + 7).append("pt; margin-bottom: 2px; }")
                .append("h2 { font-size: ").append(style.size() + 4).append("pt; margin-top: 18px; margin-bottom: 4px; }")
                .append("h3 { font-size: ").append(style.size() + 1).append("pt; margin-top: 12px; margin-bottom: 2px; }")
                .append("td, th { font-size: ").append(style.size()).append("pt; padding-right: 12px; padding-top: 2px; padding-bottom: 2px; }")
                .append("th { text-align: left; color: ").append(style.muted()).append("; font-weight: normal; }")
                .append("a { color: ").append(style.link()).append("; text-decoration: none; }")
                .append(".m { color: ").append(style.muted()).append("; }")
                .append("</style></head><body>");
        h.append("<h1>").append(esc(String.join(", ", p.names()))).append("</h1><p class=\"m\">");
        h.append(esc(switch (p.side()) {
            case BOTH -> t("profile.side.both");
            case WHITE -> t("profile.side.white");
            case BLACK -> t("profile.side.black");
        }));
        h.append(" &middot; ").append(link(p.ids(), t("profile.games", p.ids().length)));
        if (p.firstYear() > 0) {
            h.append(" &middot; ").append(p.firstYear() == p.lastYear() ? Integer.toString(p.firstYear()) : p.firstYear() + "&ndash;" + p.lastYear());
        }
        if (p.highestElo() > 0) {
            h.append(" &middot; Elo ").append(p.lowestElo() == p.highestElo() ? Integer.toString(p.highestElo()) : p.lowestElo() + "&ndash;" + p.highestElo());
        }
        h.append("</p>");
        if (p.ids().length == 0) {
            return h.append("<p>").append(esc(t("profile.none"))).append("</p></body></html>").toString();
        }

        // --- results ---
        h.append("<h2>").append(esc(t("profile.results"))).append("</h2><table cellspacing=\"0\">").append(scoreHead(""));
        if (p.side() == PlayerProfile.Side.BOTH) {
            int[] finished = new int[p.whiteIds().length + p.blackIds().length];
            System.arraycopy(p.whiteIds(), 0, finished, 0, p.whiteIds().length);
            System.arraycopy(p.blackIds(), 0, finished, p.whiteIds().length, p.blackIds().length);
            h.append(scoreRow(esc(t("profile.all")), p.total(), finished));
        }
        if (p.side() != PlayerProfile.Side.BLACK) {
            h.append(scoreRow(esc(t("profile.asWhite")), p.white(), p.whiteIds()));
        }
        if (p.side() != PlayerProfile.Side.WHITE) {
            h.append(scoreRow(esc(t("profile.asBlack")), p.black(), p.blackIds()));
        }
        h.append("</table>");
        if (p.unfinished() > 0) {
            h.append("<p class=\"m\">").append(esc(t("profile.unfinished", p.unfinished()))).append("</p>");
        }
        if (p.rated() > 0) {
            h.append("<p>").append(esc(t("profile.performance", p.performance(), p.rated()))).append("</p>");
        }
        if (!p.bands().isEmpty()) {
            h.append("<h3>").append(esc(t("profile.bands"))).append("</h3><table cellspacing=\"0\">").append(scoreHead(""));
            for (PlayerProfile.Band band : p.bands()) {
                String name = switch (band.band()) {
                    case 0 -> t("profile.band.muchStronger");
                    case 1 -> t("profile.band.stronger");
                    case 2 -> t("profile.band.equal");
                    case 3 -> t("profile.band.weaker");
                    default -> t("profile.band.muchWeaker");
                };
                h.append(scoreRow(esc(name), band.score(), band.ids()));
            }
            h.append("</table>");
        }
        if (p.years().size() > 1) {
            h.append("<h3>").append(esc(t("profile.years"))).append("</h3><table cellspacing=\"0\">").append(scoreHead(""));
            for (PlayerProfile.Year year : p.years()) {
                h.append(scoreRow(Integer.toString(year.year()), year.score(), null));
            }
            h.append("</table>");
        }
        PlayerProfile.Length length = p.length();
        if (length.wins() + length.draws() + length.losses() > 0) {
            h.append("<h3>").append(esc(t("profile.length"))).append("</h3><p>")
                    .append(esc(t("profile.length.text", length.wins(), length.draws(), length.losses())));
            if (length.shortLosses().length > 0) {
                h.append(' ').append(link(length.shortLosses(), t("profile.length.short", length.shortLosses().length, PlayerProfile.SHORT_GAME)));
            }
            h.append("</p>");
        }
        if (!p.opponents().isEmpty()) {
            h.append("<h3>").append(esc(t("profile.opponents"))).append("</h3><table cellspacing=\"0\">").append(scoreHead(""));
            for (PlayerProfile.Opponent o : p.opponents()) {
                h.append(scoreRow(esc(o.name()), o.score(), o.ids()));
            }
            h.append("</table>");
        }

        // --- openings ---
        if (p.side() != PlayerProfile.Side.BLACK && !p.whiteLines().isEmpty()) {
            h.append("<h2>").append(esc(t("profile.openings.white"))).append("</h2>").append(lines(p.whiteLines(), p.white()));
        }
        if (p.side() != PlayerProfile.Side.WHITE && !p.blackLines().isEmpty()) {
            h.append("<h2>").append(esc(t("profile.openings.black"))).append("</h2>").append(lines(p.blackLines(), p.black()));
        }

        // --- mistakes ---
        if (mistakes != null && mistakes.games() > 0) {
            h.append("<h2>").append(esc(t("profile.mistakes"))).append("</h2>");
            mistakes(h, mistakes, engine, seconds);
        }
        return h.append("</body></html>").toString();
    }

    private static void mistakes(StringBuilder h, Mistakes m, String engine, double seconds) {
        h.append("<p class=\"m\">").append(esc(t("profile.mistakes.basis", m.games(), engine, seconds)));
        if (!m.complete()) {
            h.append(' ').append(esc(t("profile.mistakes.stopped")));
        }
        h.append("</p><p>").append(esc(t("profile.mistakes.summary", Math.round(m.all().accuracy()), perGame(m.all().inaccuracies(), m.games()),
                perGame(m.all().mistakes(), m.games()), perGame(m.all().blunders(), m.games())))).append("</p>");

        h.append("<h3>").append(esc(t("profile.phases"))).append("</h3><table cellspacing=\"0\">").append(movesHead());
        String[] phases = {t("profile.phase.opening"), t("profile.phase.middlegame"), t("profile.phase.endgame")};
        for (int i = 0; i < 3; i++) {
            h.append(movesRow(phases[i], m.phases()[i]));
        }
        h.append("</table>");

        h.append("<h3>").append(esc(t("profile.standings"))).append("</h3><table cellspacing=\"0\">").append(movesHead());
        String[] standings = {t("profile.standing.won"), t("profile.standing.better"), t("profile.standing.equal"),
                t("profile.standing.worse"), t("profile.standing.lost")};
        for (int i = 0; i < 5; i++) {
            h.append(movesRow(standings[i], m.standings()[i]));
        }
        h.append("</table>");
        if (m.won() > 0) {
            h.append("<p>").append(esc(t("profile.won", m.won())));
            if (m.thrown().length > 0) {
                h.append(' ').append(link(m.thrown(), t("profile.thrown", m.thrown().length)));
            } else {
                h.append(' ').append(esc(t("profile.thrown.none")));
            }
            h.append("</p>");
        }
        if (m.lost() > 0) {
            h.append("<p>").append(esc(t("profile.lost", m.lost())));
            if (m.saved().length > 0) {
                h.append(' ').append(link(m.saved(), t("profile.saved", m.saved().length)));
            }
            h.append("</p>");
        }

        if (!m.kinds().isEmpty()) {
            h.append("<h3>").append(esc(t("profile.kinds"))).append("</h3><table cellspacing=\"0\">");
            for (Map.Entry<Annotator.Kind, Integer> kind : m.kinds().entrySet()) {
                String name = switch (kind.getKey()) {
                    case ALLOWS_MATE -> t("profile.kind.allowsMate");
                    case MISSED_MATE -> t("profile.kind.missedMate");
                    case LOSES_MATERIAL -> t("profile.kind.losesMaterial");
                    case MISSED_GAIN -> t("profile.kind.missedGain");
                    case OTHER -> t("profile.kind.other");
                };
                h.append("<tr><td>").append(esc(name)).append("</td><td align=\"right\">").append(kind.getValue()).append("</td></tr>");
            }
            h.append("</table>");
        }

        h.append("<h3>").append(esc(t("profile.repeated"))).append("</h3>");
        if (m.repeated().isEmpty()) {
            h.append("<p class=\"m\">").append(esc(t("profile.repeated.none"))).append("</p>");
        } else {
            h.append("<table cellspacing=\"0\">");
            for (PlayerMistakes.Repeated r : m.repeated()) {
                int last = r.sans().size() - 1, from = Math.max(0, last - 9);
                String symbol = r.grade() == 2 ? "??" : r.grade() == 1 ? "?" : "?!";
                h.append("<tr><td>").append(from > 0 ? "&hellip; " : "").append(esc(moves(r.sans().subList(0, last), from)))
                        .append(" <b>").append(esc(moves(r.sans(), last) + symbol)).append("</b></td><td>")
                        .append(esc(t("profile.repeated.better", Texts.sanInLetters(r.best())))).append("</td><td>")
                        .append(link(r.ids(), t("profile.repeated.times", r.ids().length))).append("</td></tr>");
            }
            h.append("</table>");
        }

        if (!m.weak().isEmpty()) {
            h.append("<h3>").append(esc(t("profile.weak"))).append("</h3><p class=\"m\">").append(esc(t("profile.weak.note")))
                    .append("</p><table cellspacing=\"0\">");
            for (PlayerMistakes.Weak w : m.weak()) {
                h.append("<tr><td>").append(esc(opening(w.eco(), w.name()))).append("</td><td>")
                        .append(link(w.ids(), t("profile.games", w.ids().length))).append("</td><td align=\"right\">")
                        .append(esc(t("profile.weak.loss", Math.round(w.loss())))).append("</td></tr>");
            }
            h.append("</table>");
        }
    }

    private static String perGame(int count, int games) {
        return String.format(Texts.language(), "%.1f", count / (double) games);
    }

    private static String movesHead() {
        return "<tr><th></th><th align=\"right\">" + esc(t("profile.col.moves")) + "</th><th align=\"right\">" + esc(t("profile.col.accuracy"))
                + "</th><th align=\"right\">?!</th><th align=\"right\">?</th><th align=\"right\">??</th><th align=\"right\">"
                + esc(t("profile.col.per100")) + "</th></tr>";
    }

    private static String movesRow(String name, Moves m) {
        if (m.moves() == 0) {
            return "";
        }
        return "<tr><td>" + esc(name) + "</td><td align=\"right\">" + m.moves() + "</td><td align=\"right\">" + Math.round(m.accuracy())
                + "&nbsp;%</td><td align=\"right\">" + m.inaccuracies() + "</td><td align=\"right\">" + m.mistakes() + "</td><td align=\"right\">"
                + m.blunders() + "</td><td align=\"right\">"
                + String.format(Texts.language(), "%.1f", 100.0 * (m.mistakes() + m.blunders()) / m.moves()) + "</td></tr>";
    }

    private static String lines(List<PlayerProfile.Line> lines, Score all) {
        StringBuilder h = new StringBuilder("<table cellspacing=\"0\">").append(scoreHead(t("profile.col.elo")));
        boolean weak = false;
        for (PlayerProfile.Line line : lines) {
            // an opening that brings clearly less than the player's games do on the whole
            boolean worse = line.score().games() >= 4 && line.score().percent() <= all.percent() - 15;
            weak |= worse;
            String name = "<b>" + esc(moves(line.sans(), 0)) + "</b>"
                    + (line.name() == null ? "" : "<br><span class=\"m\">" + esc(opening(line.eco(), line.name())) + "</span>");
            h.append(scoreRow(name + (worse ? " &#9660;" : ""), line.score(), line.ids(),
                    line.opponentElo() == 0 ? "" : Integer.toString(line.opponentElo())));
        }
        h.append("</table>");
        if (weak) {
            h.append("<p class=\"m\">&#9660; ").append(esc(t("profile.openings.weak"))).append("</p>");
        }
        return h.toString();
    }

    private static String opening(String eco, String english) {
        String name = OpeningNames.localized(english);
        return eco == null ? name : name == null ? eco : eco + " " + name;
    }

    /** Moves as they are written in a game - "1. e4 c5 2. Nf3" - from the half-move with the given index on. */
    static String moves(List<String> sans, int from) {
        StringBuilder text = new StringBuilder();
        for (int ply = from; ply < sans.size(); ply++) {
            if (ply % 2 == 0) {
                text.append(ply / 2 + 1).append(". ");
            } else if (ply == from) {
                text.append(ply / 2 + 1).append("... ");
            }
            text.append(Texts.sanInLetters(sans.get(ply))).append(ply + 1 < sans.size() ? " " : "");
        }
        return text.toString();
    }

    private static String scoreHead(String last) {
        return "<tr><th></th><th align=\"right\">" + esc(t("profile.col.games")) + "</th><th align=\"right\">+</th><th align=\"right\">=</th>"
                + "<th align=\"right\">&minus;</th><th align=\"right\">%</th><th></th>" + (last.isEmpty() ? "" : "<th align=\"right\">" + esc(last) + "</th>")
                + "</tr>";
    }

    private static String scoreRow(String name, Score s, int[] ids) {
        return scoreRow(name, s, ids, null);
    }

    /** @param name what the row is about, as HTML */
    private static String scoreRow(String name, Score s, int[] ids, String last) {
        if (s.games() == 0) {
            return "";
        }
        String games = Integer.toString(s.games());
        return "<tr><td>" + name + "</td><td align=\"right\">" + (ids == null ? games : link(ids, games)) + "</td><td align=\"right\">" + s.wins()
                + "</td><td align=\"right\">" + s.draws() + "</td><td align=\"right\">" + s.losses() + "</td><td align=\"right\">"
                + Math.round(s.percent()) + "</td><td>" + bar(s) + "</td>" + (last == null ? "" : "<td align=\"right\">" + last + "</td>") + "</tr>";
    }

    /** The share of games won, drawn and lost as a bar of three colours. */
    private static String bar(Score s) {
        int width = 120, won = Math.round(width * s.wins() / (float) s.games()), lost = Math.round(width * s.losses() / (float) s.games());
        lost = Math.min(lost, width - won); // both rounded up would be a point too many
        int drawn = width - won - lost;
        StringBuilder b = new StringBuilder("<table cellspacing=\"0\" cellpadding=\"0\" width=\"" + width + "\"><tr>");
        for (int[] part : new int[][] {{won, 0}, {drawn, 1}, {lost, 2}}) {
            if (part[0] > 0) {
                b.append("<td style=\"padding: 0\" height=\"9\" width=\"").append(part[0]).append("\" bgcolor=\"")
                        .append(part[1] == 0 ? WON : part[1] == 1 ? DRAWN : LOST).append("\"></td>");
            }
        }
        return b.append("</tr></table>").toString();
    }

    private static String link(int[] ids, String text) {
        return "<a href=\"" + GAMES + PlayerProfile.join(ids) + "\">" + esc(text) + "</a>";
    }

    /**
     * The page for a file: without its links to games, which lead nowhere outside the application,
     * and with a word on its encoding - which the text components of Java do not want to hear.
     */
    public static String withoutLinks(String html) {
        return html.replaceAll("<a href=\"" + GAMES + "[^\"]*\">(.*?)</a>", "$1")
                .replaceFirst("<head>", "<head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=utf-8\">");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
