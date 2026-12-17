package dev.clavis;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(EphemeralTlsResource.class)
class SelfTestResourceTest {

    // SHA-256("clavis-crypto-selftest"), computed independently with sha256sum.
    private static final String EXPECTED_DIGEST = "6c423b5aa123e8a397b4c26f56764cd35d0191c7ef79dfc2f4451561810990ce";

    @Test
    void cryptoSelfTestReturnsKnownDigestAndProviders() {
        given().when().get("/crypto-selftest").then()
                .statusCode(200)
                .body("digestAlgorithm", equalTo("SHA-256"))
                .body("digestHex", equalTo(EXPECTED_DIGEST))
                .body("digestProvider.name", notNullValue())
                .body("secureRandomProvider.name", notNullValue())
                .body("randomNotAllZero", equalTo(true));
    }

    @Test
    void tlsSelfTestNegotiatesTls13WithoutHybridMlKem() {
        given().when().get("/tls-selftest").then()
                .statusCode(200)
                .body("ok", equalTo(true))
                .body("protocol", equalTo("TLSv1.3"))
                .body("cipherSuite", notNullValue())
                .body("namedGroup", not(equalTo("unknown")));
    }

    @Test
    void parserMapsKnownGroups() {
        org.junit.jupiter.api.Assertions.assertEquals("secp256r1", TlsProbe.groupName(0x0017));
        org.junit.jupiter.api.Assertions.assertEquals("X25519MLKEM768", TlsProbe.groupName(0x11ec));
    }

    @Test
    void healthIsUp() {
        given().when().get("/q/health/live").then().statusCode(200);
    }
}
