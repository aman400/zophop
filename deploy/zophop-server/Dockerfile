FROM golang:1.23-alpine AS builder

WORKDIR /app
COPY go.mod go.sum ./
RUN go mod download

COPY *.go ./
COPY web ./web
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o zophop-server .

FROM scratch
COPY --from=builder /app/zophop-server /zophop-server
# Need ca-certificates for S3/SMTP TLS client calls.
COPY --from=builder /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/

LABEL org.opencontainers.image.source="https://github.com/aman400/zophop"
LABEL org.opencontainers.image.description="ZopHop Server (WSS signaling relay, ephemeral blobs, encrypted backups, S3)"
LABEL org.opencontainers.image.licenses="MIT"

ENV PORT=8081
ENV BLOB_DATA_DIR=/data

EXPOSE 8081
VOLUME ["/data"]

ENTRYPOINT ["/zophop-server"]
