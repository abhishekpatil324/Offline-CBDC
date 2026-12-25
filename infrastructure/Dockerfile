FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
WORKDIR /srv
COPY --chown=10001:10001 relay-0.1.0-SNAPSHOT.jar /srv/relay.jar
USER 10001:10001
ENTRYPOINT ["java","-Xmx256m","-jar","/srv/relay.jar","--relay.mode=SIMULATION","--relay.metrics=true","--logging.file.name=/tmp/relay.log"]
