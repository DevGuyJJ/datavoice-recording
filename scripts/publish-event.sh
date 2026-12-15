#!/usr/bin/env bash
# Publishes a recording event through the RabbitMQ management API (persistent message).
# usage: scripts/publish-event.sh RecordingStarted evt-001 call-abc-123 dev-42 2026-03-01T10:15:30Z
set -euo pipefail
[ $# -eq 5 ] || { echo "usage: $0 <type> <event_id> <call_id> <device_id> <iso-timestamp>"; exit 1; }
cd "$(dirname "$0")/.."
set -a; source .env; set +a

payload=$(printf '{"type":"%s","event_id":"%s","call_id":"%s","device_id":"%s","timestamp":"%s"}' "$@")
body=$(python3 -c 'import json,sys; print(json.dumps({"properties":{"delivery_mode":2,"content_type":"application/json"},"routing_key":"recording.events","payload":sys.argv[1],"payload_encoding":"string"}))' "$payload")

curl -sS -u "$RABBITMQ_DEFAULT_USER:$RABBITMQ_DEFAULT_PASS" -H 'content-type: application/json' \
  -X POST "http://localhost:15672/api/exchanges/%2F/recording.exchange/publish" -d "$body"
echo
