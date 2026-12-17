package dev.clavis;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * Exercises the JDK crypto path with FIPS-approved algorithms only (SHA-256,
 * the platform DRBG via SecureRandom) and reports which Provider served them.
 * It does not assert FIPS mode: it reports what the JVM is actually using.
 */
@Path("/crypto-selftest")
@Produces(MediaType.APPLICATION_JSON)
public class CryptoSelfTestResource {

    static final String INPUT = "clavis-crypto-selftest";

    public record ProviderInfo(String name, String version, String info) {
        static ProviderInfo of(Provider p) {
            return new ProviderInfo(p.getName(), p.getVersionStr(), p.getInfo());
        }
    }

    public record Result(
            String digestAlgorithm,
            String digestInput,
            String digestHex,
            ProviderInfo digestProvider,
            String secureRandomAlgorithm,
            ProviderInfo secureRandomProvider,
            int randomBytesDrawn,
            boolean randomNotAllZero,
            List<String> installedProviders,
            String redHatFipsProperty,
            String javaVersion) {}

    @GET
    public Result run() throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String digest = HexFormat.of().formatHex(md.digest(INPUT.getBytes(StandardCharsets.UTF_8)));

        SecureRandom sr = new SecureRandom();
        byte[] buf = new byte[32];
        sr.nextBytes(buf);
        boolean nonZero = false;
        for (byte b : buf) {
            nonZero |= b != 0;
        }
        Arrays.fill(buf, (byte) 0);

        return new Result(
                md.getAlgorithm(),
                INPUT,
                digest,
                ProviderInfo.of(md.getProvider()),
                sr.getAlgorithm(),
                ProviderInfo.of(sr.getProvider()),
                buf.length,
                nonZero,
                Arrays.stream(Security.getProviders()).map(p -> p.getName() + " " + p.getVersionStr()).toList(),
                System.getProperty("com.redhat.fips", "unset"),
                System.getProperty("java.runtime.version"));
    }
}
