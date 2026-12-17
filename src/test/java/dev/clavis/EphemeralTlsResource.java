package dev.clavis;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/** Mints a throwaway self-signed PKCS12 with keytool and points the HTTPS listener and TLS probe at it. */
public class EphemeralTlsResource implements QuarkusTestResourceLifecycleManager {

    private Path dir;

    @Override
    public Map<String, String> start() {
        try {
            dir = Files.createTempDirectory("clavis-tls");
            Path p12 = dir.resolve("tls.p12");
            byte[] raw = new byte[24];
            new SecureRandom().nextBytes(raw);
            String pw = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);

            String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
            ProcessBuilder pb = new ProcessBuilder(
                    keytool, "-genkeypair", "-alias", "clavis", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-sigalg", "SHA256withECDSA", "-validity", "2", "-dname", "CN=localhost",
                    "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-storetype", "PKCS12",
                    "-keystore", p12.toString(), "-storepass:env", "CLAVIS_TEST_PW");
            pb.environment().put("CLAVIS_TEST_PW", pw);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String out = new String(proc.getInputStream().readAllBytes());
            if (proc.waitFor() != 0) {
                throw new IllegalStateException("keytool failed: " + out);
            }

            int port;
            try (ServerSocket s = new ServerSocket(0)) {
                port = s.getLocalPort();
            }
            return Map.of(
                    "quarkus.tls.key-store.p12.path", p12.toString(),
                    "quarkus.tls.key-store.p12.password", pw,
                    "quarkus.http.test-ssl-port", Integer.toString(port),
                    "clavis.tls.target-url", "https://localhost:" + port + "/q/health/live",
                    "clavis.tls.trust-store-path", p12.toString(),
                    "clavis.tls.trust-store-password", pw);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void stop() {
        if (dir != null) {
            try (var files = Files.walk(dir)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            } catch (IOException ignored) {
                // best-effort temp cleanup
            }
        }
    }
}
