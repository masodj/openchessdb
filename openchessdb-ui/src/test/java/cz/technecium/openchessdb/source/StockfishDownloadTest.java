package cz.technecium.openchessdb.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StockfishDownloadTest {
    private static final byte[] PROGRAM = "#!/bin/sh\necho engine\n".repeat(60).getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path dir;
    private HttpServer server;
    private final Map<String, byte[]> pages = new HashMap<>();
    private String oldSite, oldFiles;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] page = pages.get(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(page == null ? 404 : 200, page == null ? -1 : page.length);
            if (page != null) {
                exchange.getResponseBody().write(page);
            }
            exchange.close();
        });
        server.start();
        oldSite = StockfishDownload.site;
        oldFiles = StockfishDownload.files;
        String address = "http://127.0.0.1:" + server.getAddress().getPort();
        StockfishDownload.site = address;
        StockfishDownload.files = address + "/download/";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        StockfishDownload.site = oldSite;
        StockfishDownload.files = oldFiles;
    }

    @Test
    void theBuildFollowsTheSystemAndTheProcessor() {
        assertEquals("stockfish-linux-x86-64", StockfishDownload.build("Linux", "amd64"));
        assertEquals("stockfish-linux-arm64", StockfishDownload.build("Linux", "aarch64"));
        assertEquals("stockfish-windows-x86-64", StockfishDownload.build("Windows 11", "amd64"));
        assertEquals("stockfish-windows-arm64", StockfishDownload.build("Windows 11", "aarch64"));
        assertEquals("stockfish-macos", StockfishDownload.build("Mac OS X", "aarch64"));
        assertEquals("stockfish-macos", StockfishDownload.build("Mac OS X", "x86_64"));
        assertNull(StockfishDownload.build("Linux", "i386"));
        assertNull(StockfishDownload.build("FreeBSD", "amd64"));
    }

    @Test
    void theLatestReleaseIsDownloadedCheckedAndUnpacked() throws Exception {
        byte[] archive = tarGz("stockfish/Copying.txt", "licence".getBytes(StandardCharsets.UTF_8),
                "stockfish/wiki/Home.md", new byte[700], "stockfish/stockfish-linux-x86-64-universal", PROGRAM,
                "stockfish/src/stockfish-notes", new byte[10]);
        release("sf_19", "stockfish-linux-x86-64-universal.tar.gz", archive, sha(archive));

        StockfishDownload.Release release = StockfishDownload.latest("1.0", "stockfish-linux-x86-64");
        assertEquals("sf_19", release.tag());
        assertEquals("Stockfish 19", release.name());
        assertEquals(archive.length, release.size());
        assertNull(StockfishDownload.downloaded(release, dir));

        long[] seen = new long[2];
        Path program = StockfishDownload.download(release, dir, "1.0", (bytes, of) -> {
            seen[0] = bytes;
            seen[1] = of;
        }, () -> false);
        assertEquals(dir.resolve("sf_19").resolve("stockfish-linux-x86-64-universal"), program);
        assertArrayEquals(PROGRAM, Files.readAllBytes(program));
        assertTrue(Files.isExecutable(program) || System.getProperty("os.name").toLowerCase().contains("win"));
        assertEquals("licence", Files.readString(dir.resolve("sf_19").resolve("Copying.txt")));
        assertEquals(archive.length, seen[0]);
        assertEquals(archive.length, seen[1]);
        assertEquals(program, StockfishDownload.downloaded(release, dir));
        try (var left = Files.list(dir)) {
            assertEquals(1, left.count(), "nothing but the engine's directory stays");
        }
    }

    @Test
    void aZipIsUnpackedToo() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("stockfish/"));
            zip.putNextEntry(new ZipEntry("stockfish/../../stockfish-evil.exe"));
            zip.write(1);
            zip.putNextEntry(new ZipEntry("stockfish/stockfish-windows-x86-64-universal.exe"));
            zip.write(PROGRAM);
        }
        release("sf_19", "stockfish-windows-x86-64-universal.zip", bytes.toByteArray(), sha(bytes.toByteArray()));
        StockfishDownload.Release release = StockfishDownload.latest(null, "stockfish-windows-x86-64");
        Path program = StockfishDownload.download(release, dir, null, (b, of) -> {}, () -> false);
        assertEquals("stockfish-windows-x86-64-universal.exe", program.getFileName().toString());
        assertArrayEquals(PROGRAM, Files.readAllBytes(program));
        try (var inside = Files.list(dir.resolve("sf_19"))) {
            assertEquals(1, inside.count(), "a member that leads out of the archive's folder is left alone");
        }
    }

    @Test
    void anArchiveThatIsNotTheOneDescribedIsRefused() throws Exception {
        byte[] archive = tarGz("stockfish/stockfish-linux-x86-64-universal", PROGRAM);
        release("sf_19", "stockfish-linux-x86-64-universal.tar.gz", archive, "0".repeat(64));
        StockfishDownload.Release release = StockfishDownload.latest(null, "stockfish-linux-x86-64");
        IOException e = assertThrows(IOException.class,
                () -> StockfishDownload.download(release, dir, null, (b, of) -> {}, () -> false));
        assertTrue(e.getMessage().contains("checksum"), e.getMessage());
        try (var left = Files.list(dir)) {
            assertEquals(0, left.count(), "and nothing of it stays");
        }
    }

    @Test
    void aStoppedDownloadLeavesNothing() throws Exception {
        byte[] archive = tarGz("stockfish/stockfish-linux-x86-64-universal", PROGRAM);
        release("sf_19", "stockfish-linux-x86-64-universal.tar.gz", archive, sha(archive));
        StockfishDownload.Release release = StockfishDownload.latest(null, "stockfish-linux-x86-64");
        assertNull(StockfishDownload.download(release, dir, null, (b, of) -> {}, () -> true));
        try (var left = Files.list(dir)) {
            assertEquals(0, left.count());
        }
    }

    @Test
    void aReleaseWithoutAFileForTheComputerOrWithOneFromElsewhereIsNoRelease() throws Exception {
        byte[] archive = tarGz("stockfish/stockfish-linux-x86-64-universal", PROGRAM);
        release("sf_19", "stockfish-linux-x86-64-universal.tar.gz", archive, sha(archive));
        assertThrows(IOException.class, () -> StockfishDownload.latest(null, "stockfish-macos"));
        assertThrows(IOException.class, () -> StockfishDownload.latest(null, null));
        // the answer names a file somewhere else
        pages.put("/repos/official-stockfish/Stockfish/releases/latest", ("{\"tag_name\":\"sf_19\",\"name\":\"Stockfish 19\",\"assets\":["
                + "{\"name\":\"stockfish-linux-x86-64-universal.tar.gz\",\"size\":5,"
                + "\"browser_download_url\":\"http://example.org/stockfish-linux-x86-64-universal.tar.gz\"}]}").getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> StockfishDownload.latest(null, "stockfish-linux-x86-64"));
        assertFalse(Files.exists(dir.resolve("sf_19")));
        // no checksum to check the download against, or a tag that is no name of a directory
        String asset = "{\"name\":\"stockfish-linux-x86-64-universal.tar.gz\",\"size\":5,%s\"browser_download_url\":\""
                + StockfishDownload.files + "%s/stockfish-linux-x86-64-universal.tar.gz\"}]}";
        pages.put("/repos/official-stockfish/Stockfish/releases/latest",
                ("{\"tag_name\":\"sf_19\",\"assets\":[" + asset.formatted("", "sf_19")).getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> StockfishDownload.latest(null, "stockfish-linux-x86-64"));
        pages.put("/repos/official-stockfish/Stockfish/releases/latest", ("{\"tag_name\":\"..\",\"assets\":["
                + asset.formatted("\"digest\":\"sha256:" + "0".repeat(64) + "\",", "..")).getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> StockfishDownload.latest(null, "stockfish-linux-x86-64"));
    }

    private void release(String tag, String file, byte[] archive, String sha) {
        String url = StockfishDownload.files + tag + "/" + file;
        pages.put("/download/" + tag + "/" + file, archive);
        pages.put("/repos/official-stockfish/Stockfish/releases/latest", ("{\"tag_name\":\"" + tag + "\",\"name\":\"Stockfish 19\",\"assets\":["
                + "{\"name\":\"stockfish-android-arm64-universal.tar.gz\",\"size\":1,\"browser_download_url\":\"" + url + "x\"},"
                + "{\"name\":\"" + file + "\",\"size\":" + archive.length + ",\"digest\":\"sha256:" + sha + "\","
                + "\"browser_download_url\":\"" + url + "\"}]}").getBytes(StandardCharsets.UTF_8));
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /** A tar archive, packed: pairs of a member's name and its content. */
    private static byte[] tarGz(Object... members) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            for (int i = 0; i < members.length; i += 2) {
                byte[] content = (byte[]) members[i + 1], head = new byte[512];
                byte[] name = ((String) members[i]).getBytes(StandardCharsets.UTF_8);
                System.arraycopy(name, 0, head, 0, name.length);
                byte[] size = String.format("%011o", content.length).getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(size, 0, head, 124, size.length);
                head[156] = '0';
                out.write(head);
                out.write(content);
                out.write(new byte[(512 - content.length % 512) % 512]);
            }
            out.write(new byte[1024]);
        }
        return bytes.toByteArray();
    }
}
