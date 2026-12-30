# syntax=docker/dockerfile:1

FROM golang:1.24-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY cmd ./cmd
COPY internal ./internal
ARG VERSION=dev
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath \
    -ldflags="-s -w" \
    -o /out/streaming-server ./cmd/server

FROM alpine:3.21
ARG VERSION=dev
LABEL org.opencontainers.image.source="https://github.com/Azael-Tech-Training/pirlo-rev-eng" \
      org.opencontainers.image.description="Live streaming experiment — agenda + stream proxy (Go + Datastar)" \
      org.opencontainers.image.version="${VERSION}"
RUN apk add --no-cache ca-certificates wget \
    && addgroup -g 1000 streaming \
    && adduser -D -u 1000 -G streaming streaming
WORKDIR /app
COPY --from=build /out/streaming-server /app/streaming-server
COPY templates ./templates
COPY static ./static
ENV PORT=8080 \
    ROOT_DIR=/app
EXPOSE 8080
USER 1000:1000
STOPSIGNAL SIGTERM
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${PORT}/health" >/dev/null || exit 1
ENTRYPOINT ["/app/streaming-server"]
