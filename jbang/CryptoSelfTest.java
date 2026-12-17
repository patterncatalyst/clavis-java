///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 25
//DEPS io.quarkus.platform:quarkus-bom:3.40.2.1@pom
//DEPS io.quarkus:quarkus-rest-jackson
//JAVAC_OPTIONS -parameters
//Q:CONFIG quarkus.http.port=8080

// JBang run-path: single-file Quarkus service serving /crypto-selftest only.
// The /tls-selftest endpoint and OTel wiring live in the Maven module.
//   jbang jbang/CryptoSelfTest.java   then   curl localhost:8080/crypto-selftest

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;

@Path("/crypto-selftest")
@Produces("application/json")
public class CryptoSelfTest {

    @GET
    public Map<String, Object> run() throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        SecureRandom sr = new SecureRandom();
        byte[] b = new byte[32];
        sr.nextBytes(b);
        return Map.of(
                "digestAlgorithm", md.getAlgorithm(),
                "digestHex", HexFormat.of().formatHex(md.digest("clavis-crypto-selftest".getBytes(StandardCharsets.UTF_8))),
                "digestProvider", md.getProvider().getName() + " " + md.getProvider().getVersionStr(),
                "secureRandomProvider", sr.getProvider().getName() + " " + sr.getProvider().getVersionStr());
    }
}
