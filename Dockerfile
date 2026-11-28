# ===================================================================
# Multi-stage Dockerfile for KiemJob Backend (Spring Boot 4 / Java 21)
# ===================================================================

# ── Stage 1: Build stage ──────────────────────────────────────────
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /workspace

# Cài đặt bash và dos2unix để xử lý file script Maven Wrapper trên Linux
RUN apk add --no-cache dos2unix bash

# Copy file cấu hình dependency để tận dụng Docker layer cache
COPY mvnw pom.xml ./
COPY .mvn .mvn

RUN dos2unix mvnw && chmod +x mvnw
RUN ./mvnw dependency:go-offline -B -q || true

# Copy toàn bộ mã nguồn và build package (bỏ qua test trong image build)
COPY src src
RUN ./mvnw clean package -DskipTests -B

# Trích xuất Spring Boot layertools (nếu cần) hoặc lấy trực tiếp jar
RUN cp target/*.jar app.jar

# ── Stage 2: Runtime stage ─────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runner
WORKDIR /app

# Tạo non-root user và group để tuân thủ nguyên tắc Least Privilege
RUN addgroup -S spring && adduser -S spring -G spring

# Copy file jar từ builder stage và chứng chỉ SSL AWS RDS
COPY --from=builder --chown=spring:spring /workspace/app.jar app.jar
COPY --chown=spring:spring certs/global-bundle.pem /app/certs/global-bundle.pem

# Chạy dưới quyền non-root user
USER spring:spring

# Expose cổng mặc định của Spring Boot
EXPOSE 8080

# Healthcheck cho Docker / Docker Compose (dùng wget có sẵn trên Alpine)
HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health >/dev/null || exit 1

# Mặc định chạy profile prod trong container (tránh kết nối nhầm localhost)
ENV SPRING_PROFILES_ACTIVE=prod

# Cấu hình JVM tối ưu cho Docker / ECS Fargate container (nhận biết cgroups giới hạn RAM)
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]

