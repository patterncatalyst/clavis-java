package dev.clavis;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Performs an outbound TLS 1.3 handshake and reports what was negotiated.
 * The target defaults to this service's own HTTPS listener on loopback.
 */
@Path("/tls-selftest")
@Produces(MediaType.APPLICATION_JSON)
public class TlsSelfTestResource {

    @ConfigProperty(name = "clavis.tls.target-url")
    String targetUrl;

    @Inject
    TlsProbe probe;

    @GET
    public Response run() {
        try {
            return Response.ok(probe.handshake(URI.create(targetUrl))).build();
        } catch (Exception e) {
            return Response.status(Response.Status.BAD_GATEWAY)
                    .entity(Map.of(
                            "ok", false,
                            "target", targetUrl,
                            "error", e.getClass().getName() + ": " + e.getMessage()))
                    .build();
        }
    }
}
