FROM golang:1.23-alpine AS builder

WORKDIR /app
COPY go.mod go.sum ./
RUN go mod download

COPY main.go ./
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o blob-server main.go

FROM scratch
COPY --from=builder /app/blob-server /blob-server
# Need ca-certificates for standard net/http, though not strictly required if we aren't doing client calls.
COPY --from=builder /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/

LABEL org.opencontainers.image.source="https://github.com/aman400/zophop"
LABEL org.opencontainers.image.description="ZopHop lightweight resumable encrypted blob server"
LABEL org.opencontainers.image.licenses="MIT"

ENV PORT=8081
ENV BLOB_DATA_DIR=/data

EXPOSE 8081
VOLUME ["/data"]

ENTRYPOINT ["/blob-server"]
