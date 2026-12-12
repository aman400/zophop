FROM golang:1.21-alpine AS builder

WORKDIR /app
COPY go.mod ./
RUN go mod download

COPY main.go ./
RUN CGO_ENABLED=0 GOOS=linux go build -o blob-server -ldflags="-s -w" main.go

FROM scratch
COPY --from=builder /app/blob-server /blob-server
# Need ca-certificates for standard net/http, though not strictly required if we aren't doing client calls.
COPY --from=builder /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/

ENV PORT=8081
ENV BLOB_DATA_DIR=/data

EXPOSE 8081
VOLUME ["/data"]

ENTRYPOINT ["/blob-server"]
