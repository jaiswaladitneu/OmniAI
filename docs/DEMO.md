# Five-minute demo script

Start everything as described in the README, then open http://localhost:5173.

## 1. Akka owns the conversation (1 min)
1. **AI Playground**: send "My name is Aditi."
2. Ask "What is my name?". It answers correctly, even though the browser sent only the new message.
3. Show the history held by Akka:
   `curl http://127.0.0.1:8080/api/v1/chat/sessions/<sessionId>` (the id is in the request body in DevTools → Network).
4. **Restart the Akka backend** (Ctrl+C, then `mvn exec:java`) and ask again. It still remembers, because history is reloaded from SQLite.
5. Press **New Chat** and ask again. It no longer knows.

## 2. Stop and atomic turns (30 s)
1. Send "Count from 1 to 300."
2. Press the stop button (the square). The partial reply is discarded, and the session history has no trace of it.

## 3. The inference gate (2 min), the key part
1. Open **Akka Cluster** in a second tab and point to *Live Coordination*.
2. In **Experiments**, start a benchmark with INT4 and INT8, 1 prompt, 3 repetitions and 1 warm-up.
3. Back on Akka Cluster: the gate turns **amber, "Exclusive"**, and the running lease is `benchmark`.
4. Send a chat message from the Playground while it runs. On the Cluster page it appears under **Waiting (FIFO)**, then runs *between* two benchmark runs.
5. Explain: the benchmark's numbers are never skewed by the chat, and the chat waits at most one run.

## 4. Benchmark results (30 s)
When it finishes, show the comparison: INT4 is faster and smaller, INT8 slower and larger. Model sizes come from Ollama, and the statistics are computed in Akka.

## 5. LLM insights (30 s)
**Data Analysis**: upload a CSV, open AI Insights and ask "Identify data quality issues." The answer quotes the dataset's real numbers. Only summary statistics were sent, and Akka built the prompt.

## 6. Failure handling (optional)
- Stop Python (`Ctrl+C` on uvicorn) and send a chat: you get a clean error (502), not a hang.
- Show `mvn test`: 33 Akka tests, including retries, lease reclamation and restart recovery.
