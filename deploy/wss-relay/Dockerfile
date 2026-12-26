FROM golang:1.23-alpine AS builder
WORKDIR /src
COPY go.mod main.go ./
RUN CGO_ENABLED=0 GOOS=linux go build -ldflags="-s -w" -trimpath -o /out/zophop-wss-relay .

FROM scratch
COPY --from=builder /out/zophop-wss-relay /zophop-wss-relay
LABEL org.opencontainers.image.source="https://github.com/aman400/zophop"
LABEL org.opencontainers.image.description="ZopHop zero-knowledge E2EE WebSocket signaling relay"
LABEL org.opencontainers.image.licenses="MIT"
USER 65532:65532
EXPOSE 8080
ENTRYPOINT ["/zophop-wss-relay"]
