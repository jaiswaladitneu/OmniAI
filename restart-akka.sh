#!/usr/bin/env bash
# Restarts only the Akka backend (for the "history survives a restart" demo).
cd "$(dirname "$0")"
pids=$(lsof -tiTCP:8080 -sTCP:LISTEN 2>/dev/null); [ -n "$pids" ] && kill $pids
echo "Akka stopped, starting again..."; sleep 2
(cd akka-backend && nohup mvn -q exec:java > ../logs/akka.log 2>&1 &)
for _ in $(seq 1 60); do
  curl -s -m 2 -o /dev/null http://127.0.0.1:8080/health && { echo "Akka is back ✓"; exit 0; }
  sleep 1
done
echo "Akka did not come back, see logs/akka.log"; exit 1
