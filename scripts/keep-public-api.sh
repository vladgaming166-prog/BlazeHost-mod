#!/usr/bin/env bash
# Keep the Cloudflare quick tunnel alive, ping it so it does not idle-out,
# and publish the live API URL to dist/servers.json (and GitHub when possible).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CF="${CLOUDFLARED:-/tmp/cloudflared}"
ORIGIN="${BLAZEHOST_ORIGIN:-http://127.0.0.1:8787}"
TMUX_CONF="/exec-daemon/tmux.portal.conf"
SESSION="blazehost-tunnel"
FAILS=0

tmux_cmd() {
  if [[ -f "$TMUX_CONF" ]]; then
    tmux -f "$TMUX_CONF" "$@"
  else
    tmux "$@"
  fi
}

ensure_session() {
  tmux_cmd has-session -t "=$SESSION" 2>/dev/null || tmux_cmd new-session -d -s "$SESSION" -c "$ROOT" -- "${SHELL:-bash}" -l
}

current_hostname() {
  curl -sf -m 3 http://127.0.0.1:20241/quicktunnel 2>/dev/null \
    | sed -n 's/.*"hostname":"\([^"]*\)".*/\1/p' || true
}

tunnel_ready() {
  curl -sf -m 3 http://127.0.0.1:20241/ready 2>/dev/null | grep -q '"status":200'
}

public_ip() {
  local host="$1"
  dig +short "$host" @1.1.1.1 2>/dev/null | awk '/^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$/{print; exit}'
}

public_health() {
  local host="$1"
  [[ -n "$host" ]] || return 1
  local ip
  ip="$(public_ip "$host")"
  if [[ -z "$ip" ]]; then
    ip="$(dig +short "$host" @8.8.8.8 2>/dev/null | awk '/^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$/{print; exit}')"
  fi
  [[ -n "$ip" ]] || return 1
  curl -sf -m 8 --resolve "${host}:443:${ip}" "https://${host}/health" | grep -q 'blazehost-backend'
}

push_discovery() {
  (
    cd "$ROOT"
    git rev-parse --is-inside-work-tree >/dev/null 2>&1 || exit 0
    git add -- dist/servers.json
    git diff --cached --quiet -- dist/servers.json && exit 0
    git commit -- dist/servers.json -m "Update the live public API address for login discovery."
    GIT_TERMINAL_PROMPT=0 git push -u origin HEAD
  )
}

publish_url() {
  local host="$1"
  local url="https://${host}"
  mkdir -p "$ROOT/dist"
  printf '{\n  "apiBaseUrl": "%s"\n}\n' "$url" > "$ROOT/dist/servers.json"
  echo "$url" > /tmp/blazehost-api-url
  echo "published $url"
  push_discovery || echo "discovery push skipped"
}

restart_tunnel() {
  ensure_session
  pkill -f '/tmp/cloudflared tunnel' 2>/dev/null || true
  sleep 1
  tmux_cmd send-keys -t "$SESSION:0.0" C-c 2>/dev/null || true
  sleep 1
  tmux_cmd send-keys -t "$SESSION:0.0" "$CF tunnel --no-autoupdate --protocol http2 --url $ORIGIN" C-m
}

ensure_session
last=""
while true; do
  if ! curl -sf -m 3 "$ORIGIN/health" >/dev/null; then
    sleep 5
    continue
  fi
  host="$(current_hostname)"
  if ! pgrep -f '/tmp/cloudflared tunnel' >/dev/null || ! tunnel_ready; then
    echo "restarting cloudflared"
    restart_tunnel
    for _ in $(seq 1 40); do
      sleep 2
      if tunnel_ready; then
        break
      fi
    done
    if ! tunnel_ready; then
      echo "tunnel not ready; waiting before retry"
      sleep 45
      continue
    fi
    FAILS=0
  elif [[ -n "$host" ]] && ! public_health "$host"; then
    FAILS=$((FAILS + 1))
    echo "public health failed ($FAILS) for $host"
    if [[ "$FAILS" -ge 3 ]]; then
      echo "restarting cloudflared after public health failures"
      restart_tunnel
      FAILS=0
      sleep 5
      continue
    fi
  else
    FAILS=0
  fi
  host="$(current_hostname)"
  if [[ -n "$host" && "$host" != "$last" ]]; then
    publish_url "$host"
    last="$host"
  fi
  sleep 15
done
