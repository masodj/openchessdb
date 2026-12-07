package cz.technecium.openchessdb.source;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The team competitions on the web of the Czech chess federation, www.chess.cz. The web has no
 * interface for programs, so this reads its pages: the list of the leagues and regions, the
 * competitions of a region in a season, and the PGN files attached to a competition.
 */
public final class ChessCz {
    /** The address of the web; tests point it at a server of their own. */
    static String site = "https://www.chess.cz";

    /** @param id the number of the competition on the web */
    public record Competition(String id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    /** A regional federation. */
    public record Region(String id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * @param season   the year the current season started in, e.g. "2026" for 2026/2027
     * @param national the leagues run by the federation itself, of the current season
     */
    public record Overview(String season, List<Competition> national, List<Region> regions) {}

    /**
     * One season of a league that is played every year.
     *
     * @param year the year the season started in
     * @param id   the competition that the league was in that season
     */
    public record Season(String year, String id) {}

    /** @param seasons the years the seasons on offer started in, newest first */
    public record RegionPage(List<String> seasons, List<Competition> competitions) {}

    private static final Pattern LINK = Pattern.compile("<a\\b[^>]*?href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern COMPETITION = Pattern.compile("/soutez/(\\d+)/?$");
    private static final Pattern REGION = Pattern.compile("/souteze/kraj-(\\d+)/rocnik-(\\d{4})/?$");
    private static final Pattern REGION_COMPETITION = Pattern.compile(
            "<h2[^>]*>((?:(?!<h2\\b).)*?)</h2>\\s*<a\\b[^>]*?href=\"[^\"]*/soutez/(\\d+)/?\"", Pattern.DOTALL);
    private static final Pattern LEAGUE_SEASON = Pattern.compile("(\\d{4})/\\d{4}$");
    /** The heading over the seasons of a competition ("Sezóny"), and the next heading after it. */
    private static final Pattern SEASONS_HEADING = Pattern.compile("<h\\d[^>]*>\\s*Sez[^<]*</h\\d>"), NEXT_HEADING = Pattern.compile("<h\\d\\b");
    private static final Pattern SEASON = Pattern.compile("/souteze/kraj-\\d+/rocnik-(\\d{4})/");
    private static final Pattern HEADING = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);");

    private ChessCz() {}

    /** The season as people write it, e.g. "2026/2027". */
    public static String seasonName(String year) {
        return year + "/" + (Integer.parseInt(year) + 1);
    }

    /** Reads the leagues of the current season and the regions. */
    public static Overview overview(String version) throws IOException {
        return parseOverview(page(site + "/souteze/vyber-kraje/", version));
    }

    /**
     * Reads the seasons a league was played in, newest first, from the page of one of them: the
     * federation's own leagues are not listed by season anywhere, but each names its earlier years.
     */
    public static List<Season> seasons(Competition league, String version) throws IOException {
        return parseSeasons(page(site + "/soutez/" + league.id() + "/", version));
    }

    /** Reads the competitions of a region in the season that started in the year. */
    public static RegionPage region(Region region, String year, String version) throws IOException {
        return parseRegion(page(site + "/souteze/kraj-" + region.id() + "/rocnik-" + year + "/", version));
    }

    static Overview parseOverview(String html) {
        Map<String, Competition> national = new LinkedHashMap<>();
        Map<String, Region> regions = new LinkedHashMap<>();
        String season = "";
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            String name = text(m.group(2));
            Matcher c = COMPETITION.matcher(m.group(1));
            Matcher r = REGION.matcher(m.group(1));
            if (name.isEmpty()) {
                continue;
            }
            if (c.find()) {
                national.putIfAbsent(c.group(1), new Competition(c.group(1), name)); // the menu repeats one under another name
            } else if (r.find()) {
                regions.putIfAbsent(r.group(1), new Region(r.group(1), name));
                season = season.isEmpty() ? r.group(2) : season;
            }
        }
        return new Overview(season, List.copyOf(national.values()), List.copyOf(regions.values()));
    }

    /**
     * The links of a competition's page to the same competition in other years ("Ročník 2024/2025").
     * Only those under the heading of the seasons count: a link elsewhere on the page that happens
     * to end in two years may lead to another competition.
     */
    static List<Season> parseSeasons(String html) {
        Map<String, Season> seasons = new java.util.TreeMap<>(java.util.Comparator.reverseOrder());
        Matcher heading = SEASONS_HEADING.matcher(html);
        if (!heading.find()) {
            return List.of();
        }
        Matcher next = NEXT_HEADING.matcher(html);
        String block = html.substring(heading.end(), next.find(heading.end()) ? next.start() : html.length());
        Matcher link = LINK.matcher(block);
        while (link.find()) {
            Matcher c = COMPETITION.matcher(link.group(1));
            Matcher year = LEAGUE_SEASON.matcher(text(link.group(2)));
            if (c.find() && year.find()) {
                seasons.putIfAbsent(year.group(1), new Season(year.group(1), c.group(1)));
            }
        }
        return List.copyOf(seasons.values());
    }

    static RegionPage parseRegion(String html) {
        Set<String> seasons = new LinkedHashSet<>();
        Matcher s = SEASON.matcher(html);
        while (s.find()) {
            seasons.add(s.group(1));
        }
        List<Competition> competitions = new ArrayList<>();
        Matcher c = REGION_COMPETITION.matcher(html);
        while (c.find()) {
            competitions.add(new Competition(c.group(2), text(c.group(1))));
        }
        List<String> sorted = new ArrayList<>(seasons);
        sorted.sort(java.util.Comparator.reverseOrder());
        return new RegionPage(sorted, competitions);
    }

    /** The name of the competition on its page, or an empty text. */
    static String title(String competitionPage) {
        Matcher m = HEADING.matcher(competitionPage);
        return m.find() ? text(m.group(1)) : "";
    }

    /** The addresses of the PGN files attached to the competition whose page this is, in the order of the page. */
    static List<String> pgnFiles(String competitionPage, String pageAddress) {
        Set<String> files = new LinkedHashSet<>();
        Matcher m = LINK.matcher(competitionPage);
        while (m.find()) {
            String href = unescape(m.group(1)).strip();
            if (!href.toLowerCase(java.util.Locale.ROOT).endsWith(".pgn")) {
                continue;
            }
            try {
                URI file = URI.create(pageAddress).resolve(encoded(href));
                if ("https".equals(file.getScheme()) || "http".equals(file.getScheme())) {
                    files.add(file.toASCIIString());
                }
            } catch (IllegalArgumentException e) {
                // not an address: nothing to download
            }
        }
        return List.copyOf(files);
    }

    /**
     * The address as it may be sent: file names on the web have spaces, Czech letters and brackets in
     * them, written as they are; what is escaped already stays.
     */
    static String encoded(String href) {
        StringBuilder sb = new StringBuilder();
        for (byte b : href.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if (c < 0x80 && (Character.isLetterOrDigit(c) || "-._~/:?#@!$&'()*+,;=%".indexOf(c) >= 0)) {
                sb.append(c);
            } else {
                sb.append('%').append(String.format("%02X", b & 0xff));
            }
        }
        return sb.toString();
    }

    /** The text of a piece of HTML: without tags, with the characters its entities stand for. */
    static String text(String html) {
        return unescape(html.replaceAll("<[^>]*>", " ")).replace(' ', ' ').replaceAll("\\s+", " ").strip();
    }

    private static String unescape(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String e = m.group(1);
            String r;
            try {
                r = e.startsWith("#x") ? Character.toString(Integer.parseInt(e.substring(2), 16))
                        : e.startsWith("#") ? Character.toString(Integer.parseInt(e.substring(1)))
                        : switch (e) {
                            case "amp" -> "&";
                            case "quot" -> "\"";
                            case "apos" -> "'";
                            case "lt" -> "<";
                            case "gt" -> ">";
                            case "nbsp" -> " ";
                            case "ndash" -> "–";
                            case "hellip" -> "…";
                            default -> m.group();
                        };
            } catch (IllegalArgumentException ex) {
                r = m.group();
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(r));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * The text of a PGN file whose encoding nobody states: UTF-8 if it is valid UTF-8, otherwise
     * the Windows encoding of Czech, which is what the chess programs in use here write.
     */
    static String decode(byte[] bytes) {
        return decode(bytes, Charset.forName("windows-1250"));
    }

    /** The text of a file that is UTF-8 if it is valid UTF-8, and in the other encoding otherwise. */
    static String decode(byte[] bytes, Charset otherwise) {
        try {
            String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            return s.startsWith("﻿") ? s.substring(1) : s;
        } catch (CharacterCodingException e) {
            return new String(bytes, otherwise);
        }
    }

    private static String page(String address, String version) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(40))
                .header("User-Agent", version == null ? "OpenChessDB" : "OpenChessDB/" + version).GET().build();
        try {
            HttpResponse<InputStream> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IOException("Chess.cz: HTTP " + response.statusCode());
                }
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }
}
