FROM eclipse-temurin:21-jdk AS bau
WORKDIR /app
COPY . .
RUN bash bauen.sh

FROM eclipse-temurin:21-jre
COPY --from=bau /app/build/quizturnier.jar /quizturnier.jar
ENV PORT=8080 QUIZ_ORDNER=/tmp/quiz
CMD ["java", "-Xmx256m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Djava.awt.headless=true", "-jar", "/quizturnier.jar"]
