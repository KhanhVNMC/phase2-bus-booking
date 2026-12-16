#!/bin/sh
# Assisted by: Muse Ember 1.1 via Claude Code
# Derive INSTANCE_ID from this container's own IP address (from /etc/hosts)
# when INSTANCE_ID is not already set. Container hostname is the container
# id, not backend-<n>, so the replica name is not available at runtime.
# IPs are unique among simultaneously running containers on the Compose
# network, so scaled replicas get distinct ids; folding the last two
# octets modulo 1024 keeps the result in Snowflake's 0-1023 range.
# Without this every replica would fall back to the default (1) and
# could mint duplicate IDs.
case "${INSTANCE_ID:-}" in
  "")
    INSTANCE_ID=$(awk -v h="$(hostname)" '$2 == h { split($1, a, "."); print (a[3] * 256 + a[4]) % 1024 }' /etc/hosts)
    case "${INSTANCE_ID}" in
      ""|*[!0-9]*) ;;
      *) export INSTANCE_ID ;;
    esac
    ;;
esac
exec java -jar app.jar
