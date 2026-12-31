FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY . .
RUN sh ./gradlew --no-daemon -q jar

FROM eclipse-temurin:25-jre
WORKDIR /relay
COPY --from=build /src/build/libs/relay.jar .
# The host sets PORT. PUBLIC_HOST is the address players connect to, without wss://. Render fills it in by itself.
ENV BIND=0.0.0.0 PORT=10000 TRUST_PROXY=true MAX_PER_ADDRESS=200
USER 10001
EXPOSE 10000
CMD ["java", "-Xmx200M", "-XX:+UseSerialGC", "-jar", "relay.jar"]
