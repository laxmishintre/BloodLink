FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY . .
RUN mkdir -p bin && find . -path ./test -prune -o -name "*.java" -print > sources.txt && javac -d bin @sources.txt
EXPOSE 8080
CMD ["java", "-cp", "bin", "com.bloodlink.web.Main"]
