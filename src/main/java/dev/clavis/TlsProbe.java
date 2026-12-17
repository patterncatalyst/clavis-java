package dev.clavis;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Map;
import java.util.Optional;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * TLS 1.3 client probe. The JSSE session API does not expose the negotiated key
 * exchange group, so the probe reads it from the plaintext ServerHello
 * key_share extension (RFC 8446 section 4.2.8) captured off the wire.
 */
@ApplicationScoped
public class TlsProbe {

    public record Result(
            boolean ok,
            String target,
            String protocol,
            String cipherSuite,
            String namedGroup,
            int namedGroupId,
            String peerPrincipal,
            String configuredNamedGroups) {}

    @ConfigProperty(name = "clavis.tls.trust-store-path")
    Optional<String> trustStorePath;

    @ConfigProperty(name = "clavis.tls.trust-store-password")
    Optional<String> trustStorePassword;

    @ConfigProperty(name = "clavis.tls.timeout-ms", defaultValue = "5000")
    int timeoutMs;

    public Result handshake(URI target) throws Exception {
        if (!"https".equalsIgnoreCase(target.getScheme())) {
            throw new IllegalArgumentException("target must be https");
        }
        String host = target.getHost();
        int port = target.getPort() > 0 ? target.getPort() : 443;

        SSLContext ctx = SSLContext.getInstance("TLSv1.3");
        ctx.init(null, trustManagers(), null);

        try (TeeSocket raw = new TeeSocket()) {
            raw.connect(new InetSocketAddress(host, port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            try (SSLSocket tls = (SSLSocket) ctx.getSocketFactory().createSocket(raw, host, port, true)) {
                SSLParameters params = tls.getSSLParameters();
                params.setProtocols(new String[] {"TLSv1.3"});
                params.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(params);
                tls.startHandshake();
                SSLSession s = tls.getSession();
                int group = serverHelloGroup(raw.captured());
                return new Result(
                        true,
                        target.toString(),
                        s.getProtocol(),
                        s.getCipherSuite(),
                        groupName(group),
                        group,
                        s.getPeerPrincipal().getName(),
                        System.getProperty("jdk.tls.namedGroups", "unset (JDK default)"));
            }
        }
    }

    private javax.net.ssl.TrustManager[] trustManagers() throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        if (trustStorePath.isPresent() && !trustStorePath.get().isBlank() && Files.exists(Path.of(trustStorePath.get()))) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            char[] pw = trustStorePassword.orElse("").toCharArray();
            try (InputStream in = Files.newInputStream(Path.of(trustStorePath.get()))) {
                ks.load(in, pw);
            } finally {
                java.util.Arrays.fill(pw, '\0');
            }
            tmf.init(ks);
        } else {
            tmf.init((KeyStore) null); // JVM default trust store
        }
        return tmf.getTrustManagers();
    }

    // ---- ServerHello key_share parsing -------------------------------------

    static final Map<Integer, String> GROUPS = Map.ofEntries(
            Map.entry(0x0017, "secp256r1"),
            Map.entry(0x0018, "secp384r1"),
            Map.entry(0x0019, "secp521r1"),
            Map.entry(0x001d, "x25519"),
            Map.entry(0x001e, "x448"),
            Map.entry(0x0100, "ffdhe2048"),
            Map.entry(0x0101, "ffdhe3072"),
            Map.entry(0x0102, "ffdhe4096"),
            Map.entry(0x0103, "ffdhe6144"),
            Map.entry(0x0104, "ffdhe8192"),
            Map.entry(0x11eb, "SecP256r1MLKEM768"),
            Map.entry(0x11ec, "X25519MLKEM768"),
            Map.entry(0x11ed, "SecP384r1MLKEM1024"));

    static String groupName(int id) {
        return id < 0 ? "unknown" : GROUPS.getOrDefault(id, String.format("0x%04x", id));
    }

    /** Returns the group id from the last non-HelloRetryRequest ServerHello, or -1. */
    static int serverHelloGroup(byte[] b) {
        int result = -1;
        int p = 0;
        while (p + 5 <= b.length) {
            int type = b[p] & 0xff;
            int len = u16(b, p + 3);
            int rec = p + 5;
            if (type == 22 && rec + 4 <= b.length && (b[rec] & 0xff) == 2) { // handshake / server_hello
                int q = rec + 4 + 2 + 32; // header, legacy_version, random
                if (q >= b.length) {
                    break;
                }
                q += 1 + (b[q] & 0xff) + 2 + 1; // session id, cipher suite, compression
                if (q + 2 <= b.length) {
                    int extEnd = Math.min(q + 2 + u16(b, q), b.length);
                    q += 2;
                    while (q + 4 <= extEnd) {
                        int et = u16(b, q);
                        int el = u16(b, q + 2);
                        if (et == 0x0033 && el >= 2 && q + 6 <= b.length && el != 2) { // key_share; len 2 = HRR
                            result = u16(b, q + 4);
                        }
                        q += 4 + el;
                    }
                }
            }
            p = rec + len;
        }
        return result;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }

    /** Socket that copies the first bytes read from the server (handshake flight). */
    static final class TeeSocket extends Socket {
        private final ByteArrayOutputStream cap = new ByteArrayOutputStream();
        private static final int LIMIT = 16 * 1024;

        byte[] captured() {
            return cap.toByteArray();
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new FilterInputStream(super.getInputStream()) {
                @Override
                public int read() throws IOException {
                    int v = super.read();
                    if (v >= 0 && cap.size() < LIMIT) {
                        cap.write(v);
                    }
                    return v;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    int n = super.read(buf, off, len);
                    if (n > 0 && cap.size() < LIMIT) {
                        cap.write(buf, off, Math.min(n, LIMIT - cap.size()));
                    }
                    return n;
                }
            };
        }
    }
}
