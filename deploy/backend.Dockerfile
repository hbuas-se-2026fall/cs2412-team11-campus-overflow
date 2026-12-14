# 多阶段构建（Lab 8 Step 1）：
#   build → jre → runtime
#   1) build：Maven + JDK 产出可执行 jar
#   2) jre  ：用 jdeps 分析 jar 实际依赖的 JDK 模块，jlink 生成只含这些模块的精简 JRE
#   3) runtime：仅保留精简 JRE + jar，非 root 运行
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY backend/pom.xml ./pom.xml
COPY backend/ ./
RUN mvn -B -DskipTests clean package

# 用 Spring Boot 的 tools 模式拆包，再让 jdeps 扫描真实依赖，避免漏模块导致启动期 NoClassDefFoundError
FROM eclipse-temurin:21-jdk-alpine AS jre
WORKDIR /work
COPY --from=build /src/co-bootstrap/target/campus-overflow.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --destination extracted \
 && jdeps --ignore-missing-deps --print-module-deps --multi-release 21 \
        --class-path "extracted/lib/*" extracted/app.jar > modules.txt \
 && echo "jdeps modules: $(cat modules.txt)" \
 && jlink --add-modules "$(cat modules.txt),jdk.crypto.ec,jdk.unsupported,jdk.zipfs" \
        --strip-debug --no-header-files --no-man-pages --compress=zip-6 \
        --output /opt/jre \
 && /opt/jre/bin/java -version

FROM alpine:3.20 AS runtime
RUN addgroup -S app && adduser -S app -G app \
 && apk add --no-cache wget libstdc++
COPY --from=jre /opt/jre /opt/jre
WORKDIR /app
COPY --from=build /src/co-bootstrap/target/campus-overflow.jar app.jar
RUN test -s /app/app.jar
ENV PATH="/opt/jre/bin:${PATH}"
USER app
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -Duser.timezone=UTC"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
