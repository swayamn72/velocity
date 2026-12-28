# Builds the server for hosting: docker build -t velocity-backend .
FROM rust:slim-trixie AS build
# Exactly the version we develop with.
RUN rustup toolchain install 1.101 --profile minimal && rustup default 1.101
WORKDIR /app
COPY Cargo.toml Cargo.lock build.rs ./
# Compile the libraries first. Docker keeps this step until Cargo.toml changes.
RUN mkdir src && echo 'fn main() {}' > src/main.rs && cargo build --release --locked && rm -r src
COPY migrations migrations
COPY src src
RUN touch src/main.rs && cargo build --release --locked

FROM debian:trixie-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/target/release/velocity-backend /usr/local/bin/
# Not as root, so a break-in can do less.
USER nobody
ENV BIND_ADDRESS=0.0.0.0:8080
EXPOSE 8080
CMD ["velocity-backend"]
