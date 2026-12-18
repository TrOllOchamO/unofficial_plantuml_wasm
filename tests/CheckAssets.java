// PROVENANCE: in-house harness (asset drift check). Category: GLUE (test).
// The corpus <img:https://plantuml.com/...> cases are rendered from COMMITTED
// assets (tests/assets/std/*) on both sides for byte-determinism, so the byte
// tests never touch the network. This out-of-band check compares each pinned
// asset with the current upstream image and WARNS on drift (it never fails:
// upstream changing its logo is not our regression, but we want to know so we
// can re-pin deliberately). Network-optional: an unreachable host is skipped.
//
// Run: java tests/CheckAssets.java
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;

public class CheckAssets {
    static final Map<String, String> PINS = Map.of(
            "https://plantuml.com/logo3.png",       "tests/assets/std/logo3.png",
            "https://plantuml.com/sourceforge.jpg", "tests/assets/std/sourceforge.png");

    static String sha(byte[] b) throws Exception {
        var d = MessageDigest.getInstance("SHA-256").digest(b);
        var sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        var http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10)).build();
        int drift = 0, checked = 0, skipped = 0;
        for (var e : PINS.entrySet()) {
            Path local = Path.of(e.getValue());
            if (!Files.exists(local)) {
                System.out.println("MISSING pinned asset " + local);
                drift++; continue;
            }
            String localSha = sha(Files.readAllBytes(local));
            byte[] live;
            try {
                var resp = http.send(HttpRequest.newBuilder(URI.create(e.getKey()))
                        .timeout(Duration.ofSeconds(20)).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() != 200) { System.out.println("SKIP " + e.getKey()
                        + " (HTTP " + resp.statusCode() + ")"); skipped++; continue; }
                live = resp.body();
            } catch (Exception ex) {
                System.out.println("SKIP " + e.getKey() + " (unreachable: " + ex.getMessage() + ")");
                skipped++; continue;
            }
            checked++;
            String liveSha = sha(live);
            if (localSha.equals(liveSha)) {
                System.out.println("OK    " + e.getValue() + " matches upstream ("
                        + Files.size(local) + " bytes)");
            } else {
                System.out.println("DRIFT " + e.getValue() + ": pinned " + localSha.substring(0, 12)
                        + " (" + Files.size(local) + "b) != upstream " + liveSha.substring(0, 12)
                        + " (" + live.length + "b) -> re-pin deliberately if intended");
                drift++;
            }
        }
        System.out.println("[check-assets] " + checked + " checked, " + drift + " drift, "
                + skipped + " skipped (network)");
        // Never fail the build: drift is informational (deliberate re-pin decision).
    }
}
