#!/usr/bin/env bash
# Leitet einen Port von aussen auf das LLM weiter, das nur auf 127.0.0.1 lauscht.
# Nötig, wenn der Server im Container/Docker läuft und das LLM (STrata) nur
# auf localhost gebunden ist.
#
#   ./strata-forward.sh          # lauscht auf 0.0.0.0:47832 -> 127.0.0.1:47831
#
# Danach im Server: STRATA_URL=http://host.docker.internal:47832/v1
LISTEN_PORT="${1:-47832}"
TARGET="${2:-127.0.0.1:47831}"
echo "Forward 0.0.0.0:${LISTEN_PORT} -> ${TARGET}  (Strg+C zum Beenden)"
exec socat TCP-LISTEN:"${LISTEN_PORT}",bind=0.0.0.0,fork,reuseaddr "TCP:${TARGET}"
