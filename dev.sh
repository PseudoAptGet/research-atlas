#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND="$ROOT/backend"

if ! pg_isready -h localhost -p 5432 >/dev/null 2>&1; then
  brew services start postgresql@19
fi

(cd "$BACKEND" && mvn spring-boot:run) &
SPRING_PID=$!
(cd "$ROOT/frontend" && npm run dev) &
VITE_PID=$!

# Compile backend source edits so Spring Boot DevTools can restart the app.
watch_backend() {
  local previous="" current
  while true; do
    current=$(find "$BACKEND/src/main" -type f -exec cksum {} \; 2>/dev/null | cksum)
    if [[ -n "$previous" && "$current" != "$previous" ]]; then
      echo "Backend change detected; compiling for DevTools restart..."
      (cd "$BACKEND" && mvn -q compile) || echo "Backend compile failed; fix the error and save again."
    fi
    previous="$current"
    sleep 1
  done
}
watch_backend &
WATCH_PID=$!

cleanup() {
  kill "$SPRING_PID" "$VITE_PID" "$WATCH_PID" 2>/dev/null || true
  wait 2>/dev/null || true
}
trap cleanup EXIT INT TERM
wait "$SPRING_PID" "$VITE_PID" "$WATCH_PID"
