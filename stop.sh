#!/usr/bin/env bash
# Stops the frontend, Akka backend and Python service. Ollama keeps running.
for port in 5173 8080 8000; do
  pids=$(lsof -tiTCP:$port -sTCP:LISTEN 2>/dev/null)
  if [ -n "$pids" ]; then kill $pids && echo "stopped port $port"; else echo "port $port not running"; fi
done
