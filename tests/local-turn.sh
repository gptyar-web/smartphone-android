#!/usr/bin/env bash
# Source this only on a fresh isolated CI host. There is no public listener.
set -euo pipefail
test "$API_URL" = 'http://127.0.0.1:54321'
: "$RUNNER_TEMP"
umask 077
cfg="$RUNNER_TEMP/turn.conf"
local_env="$RUNNER_TEMP/turn.env"
secret="$(openssl rand -hex 32)"
printf 'TURN_URLS=turn:127.0.0.1:3478?transport=udp\nTURN_SHARED_SECRET=%s\n' "$secret" > "$local_env"
cat > "$cfg" <<CONFIG
listening-ip=127.0.0.1
relay-ip=127.0.0.1
listening-port=3478
realm=telefon.invalid
use-auth-secret
static-auth-secret=$secret
min-port=54100
max-port=54198
total-quota=30
no-cli
no-tls
no-dtls
no-tcp-relay
no-multicast-peers
no-software-attribute
allow-loopback-peers
denied-peer-ip=0.0.0.0-255.255.255.255
allowed-peer-ip=127.0.0.1
pidfile=$RUNNER_TEMP/turn.pid
log-file=stdout
CONFIG
unset secret
turnserver -c "$cfg" > "$RUNNER_TEMP/turn-local.log" 2>&1 &
relay_pid=$!
sleep 1
kill -0 "$relay_pid"
export TH_LOCAL_RELAY=1
