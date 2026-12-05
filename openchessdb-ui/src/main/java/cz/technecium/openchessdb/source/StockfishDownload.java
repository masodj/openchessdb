package cz.technecium.openchessdb.source;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Gets the Stockfish engine for this computer: the latest release of the Stockfish project on
 * GitHub, the build for this system and processor. The archive is checked against the checksum
 * GitHub gives for it, and the engine program and its licence are unpacked from it.
 *
 * <p>Stockfish is not part of OpenChessDB and is not passed on by it: the user's computer takes
 * it from the project itself. It is free software under the GNU General Public License 3.
 */
public final class StockfishDownload {
    /** The address of GitHub's interface; tests point it at a server of their own. */
    static String site = "https://api.github.com";
    /** Where the files of the releases are; nothing is downloaded from anywhere else. */
    static String files = "https://github.com/official-stockfish/Stockfish/releases/download/";
    private static final String REPOSITORY = "/repos/official-stockfish/Stockfish";
    /** No archive of the engine is anywhere near this; one that is larger is something else. */
    private static final long ARCHIVE_AT_MOST = 400L << 20, PROGRAM_AT_MOST = 1L << 30;

    /**
     * A release of Stockfish with the file for this computer.
     *
     * @param tag    the release's tag, as "sf_17.1"
     * @param name   its name, as "Stockfish 17.1"
     * @param file   the name of the archive
     * @param url    where the archive is
     * @param size   the archive's length in bytes, 0 if not given
     * @param sha256 its SHA-256 checksum in hexadecimal, as GitHub gives it
     */
    public record Release(String tag, String name, String file, String url, long size, String sha256) {}

    /** How far the download is. */
    public interface Progress {
        void downloaded(long bytes, long of);
    }

    private StockfishDownload() {}

    /** The directory the engines downloaded by the application are kept in. */
    public static Path directory() {
        return SourceList.directory().resolveSibling("engines");
    }

    /**
     * What the archives for a system and a processor are called, without the kind of archive:
     * "stockfish-linux-x86-64". Null for a computer the project has no build for.
     */
    static String build(String os, String arch) {
        String system = os.toLowerCase(Locale.ROOT), processor = arch.toLowerCase(Locale.ROOT);
        boolean x64 = processor.equals("amd64") || processor.equals("x86_64");
        boolean arm64 = processor.equals("aarch64") || processor.equals("arm64");
        if (system.contains("mac")) {
            return x64 || arm64 ? "stockfish-macos" : null;
        }
        if (system.contains("win")) {
            return x64 ? "stockfish-windows-x86-64" : arm64 ? "stockfish-windows-arm64" : null;
        }
        if (system.contains("linux")) {
            return x64 ? "stockfish-linux-x86-64" : arm64 ? "stockfish-linux-arm64"
                    : processor.equals("riscv64") ? "stockfish-linux-riscv64" : null;
        }
        return null;
    }

    /** Whether there is a Stockfish to download for this computer. */
    public static boolean available() {
        return build(System.getProperty("os.name", ""), System.getProperty("os.arch", "")) != null;
    }

    /**
     * Asks GitHub for the latest release and picks the file for this computer.
     *
     * @param version the application's version, to tell the server who is asking; may be null
     * @throws IOException if GitHub cannot be asked or the release has no file for this computer
     */
    public static Release latest(String version) throws IOException {
        return latest(version, build(System.getProperty("os.name", ""), System.getProperty("os.arch", "")));
    }

    static Release latest(String version, String build) throws IOException {
        if (build == null) {
            throw new IOException("There is no Stockfish for this computer");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(site + REPOSITORY + "/releases/latest")).timeout(Duration.ofSeconds(20))
                .header("User-Agent", agent(version)).header("Accept", "application/vnd.github+json").GET().build();
        Object json;
        try {
            HttpResponse<String> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("GitHub: HTTP " + response.statusCode());
            }
            json = Json.parse(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("GitHub: " + e.getMessage());
        }
        String tag = Json.text(json, "tag_name"), name = Json.text(json, "name");
        if (!tag.matches("\\w[\\w.\\-]{0,39}")) { // it names a directory: nothing that leads out of the engines' one
            throw new IOException("GitHub: not a release: " + tag);
        }
        Release found = null;
        for (Object asset : Json.list(json, "assets")) {
            String file = Json.text(asset, "name"), url = Json.text(asset, "browser_download_url");
            // "stockfish-linux-x86-64-universal.tar.gz"; of the builds for one processor each, of older releases, none is picked
            if (!file.matches(java.util.regex.Pattern.quote(build) + "(-universal)?\\.(tar\\.gz|tgz|tar|zip)")
                    || !url.equals(files + tag + "/" + file)) {
                continue;
            }
            String digest = Json.text(asset, "digest").toLowerCase(Locale.ROOT);
            if (!digest.matches("sha256:[0-9a-f]{64}")) {
                continue; // nothing to check the download against: a program is not run on trust
            }
            String sha256 = digest.substring(7);
            if (found == null || file.contains("universal")) {
                found = new Release(tag, name.isBlank() || name.length() > 60 ? tag : name.strip(), file, url,
                        Json.number(asset, "size"), sha256);
            }
        }
        if (found == null) {
            throw new IOException("The release " + tag + " has no Stockfish for this computer (" + build + ")");
        }
        return found;
    }

    /** The engine program of a release, if it was downloaded before; null otherwise. */
    public static Path downloaded(Release release, Path directory) throws IOException {
        Path home = directory.resolve(release.tag());
        if (Files.isDirectory(home)) {
            try (var inside = Files.list(home)) {
                return inside.filter(f -> isProgram(f.getFileName().toString()) && Files.isRegularFile(f)).findFirst().orElse(null);
            }
        }
        return null;
    }

    /**
     * Downloads the archive of the release, checks it and unpacks the engine into a directory of
     * its own under {@code directory}.
     *
     * @param stopped asked now and then; when it says yes, the download is given up and null returned
     * @return the engine program, or null if stopped
     * @throws IOException if the download fails, the archive is not the one GitHub describes, or holds no engine
     */
    public static Path download(Release release, Path directory, String version, Progress progress, BooleanSupplier stopped)
            throws IOException {
        if (!release.url().startsWith(files)) {
            throw new IOException("Not a file of the Stockfish project: " + release.url());
        }
        Files.createDirectories(directory);
        Path archive = Files.createTempFile(directory, "stockfish", ".part");
        Path unpacked = Files.createTempDirectory(directory, "stockfish");
        try {
            if (!fetch(release, archive, version, progress, stopped)) {
                return null;
            }
            Path program = unpack(archive, release.file(), unpacked);
            program.toFile().setExecutable(true, false);
            Path home = directory.resolve(release.tag());
            delete(home);
            Files.move(unpacked, home, StandardCopyOption.ATOMIC_MOVE);
            return home.resolve(program.getFileName());
        } finally {
            for (Path left : new Path[] {archive, unpacked}) {
                try {
                    delete(left);
                } catch (IOException e) {
                    // what is left over is in the way of nothing; the outcome stays what it was
                }
            }
        }
    }

    private static boolean fetch(Release release, Path archive, String version, Progress progress, BooleanSupplier stopped)
            throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(release.url())).timeout(Duration.ofMinutes(30))
                .header("User-Agent", agent(version)).GET().build();
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        long total = 0;
        try {
            HttpResponse<InputStream> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(archive)) {
                if (response.statusCode() != 200) {
                    throw new IOException("GitHub: HTTP " + response.statusCode());
                }
                long length = release.size() > 0 ? release.size() : response.headers().firstValueAsLong("Content-Length").orElse(0);
                byte[] buffer = new byte[1 << 16];
                for (int n; (n = in.read(buffer)) >= 0; ) {
                    if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                        return false;
                    }
                    total += n;
                    if (total > ARCHIVE_AT_MOST) {
                        throw new IOException("The archive is larger than any Stockfish");
                    }
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    progress.downloaded(total, length);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (IOException e) {
            if (stopped.getAsBoolean()) {
                return false; // a read that was waiting when the download was given up
            }
            throw e;
        }
        if (release.size() > 0 && total != release.size()) {
            throw new IOException("The download is not complete: " + total + " bytes of " + release.size());
        }
        if (release.sha256() == null || !release.sha256().equals(HexFormat.of().formatHex(digest.digest()))) {
            throw new IOException("The downloaded archive is not the one GitHub describes (its checksum differs)");
        }
        return true;
    }

    /** A member of the archive that is the engine program: "stockfish-linux-x86-64-universal", "stockfish-windows-x86-64-universal.exe". */
    private static boolean isProgram(String file) {
        return file.matches("stockfish[\\w.\\-]*") && !file.matches("(?i).*\\.(txt|md|part)");
    }

    /** Whether a member is unpacked: the program and the licence, both right in the archive's one folder. */
    private static String wanted(String member) {
        String[] parts = member.split("/");
        if (parts.length != 2) {
            return null;
        }
        String file = parts[1];
        return isProgram(file) || file.equalsIgnoreCase("Copying.txt") ? file : null;
    }

    /** Unpacks the program and the licence into the directory and returns the program. */
    static Path unpack(Path archive, String name, Path directory) throws IOException {
        Path program = null;
        try (InputStream file = new BufferedInputStream(Files.newInputStream(archive), 1 << 16)) {
            if (name.endsWith(".zip")) {
                ZipInputStream zip = new ZipInputStream(file);
                for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                    String wanted = e.isDirectory() ? null : wanted(e.getName());
                    if (wanted != null) {
                        Path to = directory.resolve(wanted);
                        copy(zip, Long.MAX_VALUE, to);
                        program = isProgram(wanted) ? to : program;
                    }
                }
            } else {
                InputStream tar = name.endsWith(".tar") ? file : new GZIPInputStream(file, 1 << 16);
                byte[] head = new byte[512];
                while (tar.readNBytes(head, 0, 512) == 512 && head[0] != 0) {
                    String member = text(head, 345, 155);
                    member = (member.isEmpty() ? "" : member + "/") + text(head, 0, 100);
                    long size = Long.parseLong("0" + text(head, 124, 12).trim(), 8);
                    String wanted = head[156] == '0' || head[156] == 0 ? wanted(member) : null;
                    if (wanted != null) {
                        Path to = directory.resolve(wanted);
                        copy(tar, size, to);
                        program = isProgram(wanted) ? to : program;
                    } else {
                        tar.skipNBytes(size);
                    }
                    tar.skipNBytes((512 - size % 512) % 512);
                }
            }
        } catch (NumberFormatException | EOFException e) {
            throw new IOException("The archive is damaged");
        }
        if (program == null) {
            throw new IOException("The archive holds no engine");
        }
        return program;
    }

    private static String text(byte[] b, int from, int length) {
        int end = from;
        while (end < from + length && b[end] != 0) {
            end++;
        }
        return new String(b, from, end - from, StandardCharsets.UTF_8);
    }

    private static void copy(InputStream in, long length, Path to) throws IOException {
        byte[] buffer = new byte[1 << 16];
        long left = length, written = 0;
        try (OutputStream out = Files.newOutputStream(to)) {
            while (left > 0) {
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n < 0) {
                    if (length == Long.MAX_VALUE) {
                        break;
                    }
                    throw new EOFException();
                }
                written += n;
                if (written > PROGRAM_AT_MOST) {
                    throw new IOException("The archive holds more than an engine");
                }
                out.write(buffer, 0, n);
                left -= n;
            }
        }
    }

    private static void delete(Path directory) throws IOException {
        if (Files.isDirectory(directory)) {
            try (var inside = Files.list(directory)) {
                for (Path f : inside.toList()) {
                    Files.deleteIfExists(f);
                }
            }
        }
        Files.deleteIfExists(directory);
    }

    private static String agent(String version) {
        return version == null ? "OpenChessDB" : "OpenChessDB/" + version;
    }
}
