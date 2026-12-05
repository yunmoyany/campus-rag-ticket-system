# 校园问答后端镜像：多阶段构建（Maven 编译 -> JRE 运行）
# 构建上下文：backend/    用法见 deploy/docker-compose.yml
ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-17
ARG JRE_IMAGE=eclipse-temurin:17-jre-jammy

FROM ${MAVEN_IMAGE} AS build
ARG MAVEN_MIRROR=https://maven.aliyun.com/repository/public
WORKDIR /build

# 国内服务器直连 repo.maven.apache.org 很慢，默认走阿里云镜像
RUN mkdir -p /root/.m2 && cat > /root/.m2/settings.xml <<'EOF'
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <mirrors>
    <mirror>
      <id>mirror</id>
      <mirrorOf>*</mirrorOf>
      <url>https://maven.aliyun.com/repository/public</url>
    </mirror>
  </mirrors>
</settings>
EOF

COPY pom.xml ./
RUN mvn -B -q -DskipTests dependency:go-offline || true
COPY src ./src
RUN mvn -B -DskipTests package && \
    cp "$(ls target/*.jar | grep -v original | head -n1)" /build/app.jar

FROM ${JRE_IMAGE}
ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    JAVA_OPTS="-XX:MaxRAMPercentage=70 -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"
RUN apt-get update && apt-get install -y --no-install-recommends curl tzdata \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/app.jar /app/app.jar
# 上传资料落在 /app/data（compose 里挂命名卷），容器以非 root 运行
RUN mkdir -p /app/data/uploads /app/config \
 && groupadd -r app && useradd -r -g app -u 10001 app \
 && chown -R app:app /app
USER app
EXPOSE 8080
ENTRYPOINT ["sh","-c","exec java $JAVA_OPTS -jar /app/app.jar"]
