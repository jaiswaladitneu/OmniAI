#!/usr/bin/env bash
# Starts the whole OmniAI stack: Ollama, Python service, Akka backend, frontend.
# Usage: ./start.sh        Stop everything with: ./stop.sh
set -u
cd "$(dirname "$0")"
ROOT="$(pwd)"
mkdir -p logs

wait_for() {  # name, url, seconds
  printf "  waiting for %s" "$1"
  for _ in $(seq 1 "$3"); do
    if curl -s -m 2 -o /dev/null "$2"; then echo " ✓"; return 0; fi
    printf "."; sleep 1
  done
  echo " ✗ (see logs/)"; return 1
}

in_use() { lsof -tiTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; }

echo "1/4 Ollama"
if curl -s -m 2 -o /dev/null http://localhost:11434/api/tags; then
  echo "  already running ✓"
else
  nohup ollama serve > logs/ollama.log 2>&1 &
  wait_for "Ollama" http://localhost:11434/api/tags 30 || exit 1
fi

echo "2/4 Python service (port 8000)"
if in_use 8000; then echo "  already running ✓"; else
  (cd ai-services && nohup .venv/bin/uvicorn app.main:app --port 8000 > "$ROOT/logs/python.log" 2>&1 &)
  wait_for "Python" http://127.0.0.1:8000/health 30 || exit 1
fi

echo "3/4 Akka backend (port 8080)"
if in_use 8080; then echo "  already running ✓"; else
  (cd akka-backend && nohup mvn -q compile exec:java > "$ROOT/logs/akka.log" 2>&1 &)
  wait_for "Akka" http://127.0.0.1:8080/health 120 || exit 1
fi

echo "4/4 Frontend (port 5173)"
if in_use 5173; then echo "  already running ✓"; else
  (cd frontend && nohup npm run dev > "$ROOT/logs/frontend.log" 2>&1 &)
  wait_for "frontend" http://localhost:5173 60 || exit 1
fi

echo
echo "OmniAI is running → open http://localhost:5173"
echo "Logs are in logs/.  Stop everything with ./stop.sh"
