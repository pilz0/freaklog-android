# Fuzzing image for ClusterFuzzLite (.github/workflows/fuzz.yml).
FROM gcr.io/oss-fuzz-base/base-builder-jvm@sha256:8fb0c1b36d82a30c3449ad0cb5852dfa25b2953b1d74b73bc4956e5879ef727a

# Keep the versions in step with gradle/libs.versions.toml.
RUN curl -fsSL -o /tmp/kotlin.zip https://github.com/JetBrains/kotlin/releases/download/v2.4.21/kotlin-compiler-2.4.21.zip \
  && echo "7cc140e76daf416a0424a5557f99afd7ca89ebd463ea1101261e3e01c33e75cd  /tmp/kotlin.zip" | sha256sum -c - \
  && unzip -q /tmp/kotlin.zip -d /opt \
  && rm /tmp/kotlin.zip \
  && curl -fsSL -o /opt/org-json.jar https://repo1.maven.org/maven2/org/json/json/20261213/json-20261213.jar \
  && echo "a7c05b8479650a14f0cd84efc117682b942d911306960c078f4c4d2cfec31a5c  /opt/org-json.jar" | sha256sum -c -

COPY . $SRC/freaklog
WORKDIR $SRC/freaklog
COPY .clusterfuzzlite/build.sh $SRC/
