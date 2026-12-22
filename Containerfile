# clavis-java: multi-stage, UBI-only, images referenced by digest.
# Build: podman build --pull --no-cache -f Containerfile -t clavis-java:dev .
# (--no-cache so the RPM upgrade step below fetches current fixes)
#
# Pins (docs/SURVEY.md): ubi10/openjdk-25:1.24 and ubi10/openjdk-25-runtime:1.24.
# No crypto provider is bundled: TLS and digests come from the JDK in the
# runtime image (Red Hat build, FIPS-capable). The Quarkus "quarkus-app"
# fast-jar layout is used, not an uber-jar.

# ---- Stage 1: build ---------------------------------------------------------
FROM registry.access.redhat.com/ubi10/openjdk-25:1.24@sha256:9b2952a5c28173a7017aeeb78ee69f97846f8d0967d1fe704362b254913d91b6 AS build

USER 0
RUN mkdir /build && chown 185:0 /build
USER 185
WORKDIR /build
COPY --chown=185:0 pom.xml .
COPY --chown=185:0 src ./src
RUN mvn -B -ntp package -DskipTests -Dmaven.javadoc.skip=true

# ---- Stage 2: runtime -------------------------------------------------------
FROM registry.access.redhat.com/ubi10/openjdk-25-runtime:1.24@sha256:21c2251e4f3a405eaed17b50a4d844b4d8603bd56c6ccd4023bea844a0048827

ENV LANGUAGE='en_US:en'

# Apply RPM fixes Red Hat has shipped since the base digest was built. The scan
# gate fails an image with a fixable Important or Critical CVE, and a base image
# can lag its own errata by days. The pin above still names a reviewed base;
# this step only moves its packages to their latest fixed releases. The image
# digest therefore varies between rebuilds; the pipeline's SBOM records the exact
# RPM set of each digest it builds.
USER 0
RUN microdnf -y upgrade --refresh --setopt=install_weak_deps=0 && microdnf clean all

COPY --from=build --chown=185 /build/target/quarkus-app/lib/ /deployments/lib/
COPY --from=build --chown=185 /build/target/quarkus-app/*.jar /deployments/
COPY --from=build --chown=185 /build/target/quarkus-app/app/ /deployments/app/
COPY --from=build --chown=185 /build/target/quarkus-app/quarkus/ /deployments/quarkus/
COPY --chown=185 --chmod=0555 scripts/entrypoint.sh /deployments/entrypoint.sh

EXPOSE 8080 8443
USER 185

# ---- FIPS TLS 1.3 workaround: exclude X25519MLKEM768 -------------------------
# JEP 527 adds hybrid post-quantum key exchange (X25519MLKEM768, plus the
# SecP*MLKEM variants) to the default TLS 1.3 named-group list. When the JVM
# runs in Red Hat FIPS mode, RedHatFIPSFilter rejects the ML-KEM-768 algorithm
# and the JDK's NamedGroup class initialiser throws NoSuchAlgorithmException
# for "ML-KEM-768". That failure is in static init, so it breaks EVERY TLS 1.3
# handshake in the process, not just the hybrid group.
# Fix: pin jdk.tls.namedGroups to an explicit classical, FIPS-approved list that
# leaves out every ML-KEM hybrid (and x25519/x448, which are not FIPS-approved
# for key agreement). jdk.tls.namedGroups is a System property, not a
# java.security property, so a java.security drop-in cannot carry it; it is
# baked in via JAVA_TOOL_OPTIONS, which the JVM reads before any class init.
# Remove once the upstream filter/NamedGroup interaction is fixed.
# NOTE: needs a FIPS host to verify the failure and the fix; not verified in CI.
#
# MANDREL-414: the native-image path needs the same exclusion at BUILD time
# (-Djdk.tls.namedGroups=... on the native-image command line) because static
# initialisation can run during image build. Native is deferred; r00 is JVM only.
ENV JAVA_TOOL_OPTIONS="-Djdk.tls.namedGroups=secp256r1,secp384r1,secp521r1,ffdhe2048,ffdhe3072,ffdhe4096,ffdhe6144,ffdhe8192"
ENV JAVA_OPTS_APPEND="-Dquarkus.http.host=0.0.0.0 -Djava.util.logging.manager=org.jboss.logmanager.LogManager"
ENV JAVA_APP_JAR="/deployments/quarkus-run.jar"

ENTRYPOINT ["/deployments/entrypoint.sh"]
