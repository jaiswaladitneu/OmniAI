# Presentation runbook

Keep this file open during the presentation. Every command runs from the project folder:

```bash
cd ~/Desktop/OmniAI
```

---

## A. Before class (30 minutes before)

| # | Do this | You should see |
|---|---|---|
| 1 | `./start.sh` | Four ✓ lines and `OmniAI is running` |
| 2 | Open http://localhost:5173 | The OmniAI home page |
| 3 | **Warm up chat:** in AI Playground send `hi` | A reply (the first one is slow, that's normal) |
| 4 | **Warm up benchmarks:** in Experiments run INT4 + INT8, 1 repetition, 0 warm-ups, then delete it | It completes |
| 5 | **Prepare the benchmark form:** INT4 + INT8, prompt `Explain a mutex in two sentences.`, 3 repetitions, 1 warm-up, 128 max tokens | The form keeps these settings |
| 6 | Press **New Chat** in the Playground | Empty chat |
| 7 | Open 4 tabs in this order: **Playground · Akka Cluster · Experiments · Data Analysis** | |
| 8 | Keep one terminal open in `~/Desktop/OmniAI` | Ready for the restart demo |

If step 1 shows ✗, run `./stop.sh`, then `./start.sh` again. Still ✗? Look in `logs/` (for example `logs/akka.log`).

---

## B. During the presentation

Present slides 1 to 13, then do the demo, then slides 14 to 17.

### Demo (about 5 minutes)

**1. Chat memory** (Playground tab)
- Type: `My name is Aditi. Reply in one sentence.`
- Type: `What is my name?` → it says Aditi
- Say: *"The browser only sent this one question. Akka added the history."*

**2. Stop**
- Type: `Count from 1 to 300.`
- Click the **square stop button** while it's writing
- Say: *"The unfinished turn is thrown away, so it never enters history."*

**3. History survives a restart** (terminal)
- Run: `./restart-akka.sh` → wait for `Akka is back ✓` (about 15 s)
- In the Playground ask: `What is my name?` → still says Aditi
- Say: *"The backend restarted, and the session reloaded its history from SQLite."*

**4. New Chat**
- Click **New Chat**, ask `What is my name?` → it doesn't know

**5. The inference gate** (the highlight)
- **Experiments** tab → press **Start**
- **Akka Cluster** tab → the gate slots turn **amber**: "Exclusive: benchmark run in progress"
- **Playground** tab → send `Say hi.`
- **Akka Cluster** tab → `chat` shows under **Waiting (FIFO)**, then runs between benchmark runs
- Say: *"The benchmark has the model to itself, so its timings stay clean, and the chat waits at most one run."*
- When it finishes, the **Experiments** tab shows the INT4 vs INT8 results

**6. Data insights**
- **Data Analysis** tab → upload `docs/demo-data/sales.csv`
- Open **AI Insights** → click **Identify data quality issues** → send
- Say: *"Only statistics were sent, not the rows. Akka built the prompt."*

---

## C. If something goes wrong

| Problem | Fix |
|---|---|
| A page shows an error or nothing loads | `./stop.sh` then `./start.sh` |
| Chat is very slow the first time | The model is loading. Wait, or warm up before class |
| `./restart-akka.sh` doesn't say `Akka is back` | Run `./start.sh` (it starts only what's missing) |
| Ollama isn't responding | Run `ollama serve` in a new terminal, then `./start.sh` |
| Nothing works at all | Show the tests instead: `cd akka-backend && mvn test` (33 tests pass in about 10 s), and use slide 8 as the evidence |

---

## D. After class

```bash
./stop.sh
```

This stops the frontend, Akka and Python. Ollama keeps running.

---

## The 3 scripts at a glance

| Script | What it does |
|---|---|
| `./start.sh` | Starts everything that isn't already running, and waits until each part is ready |
| `./stop.sh` | Stops the frontend, Akka and Python |
| `./restart-akka.sh` | Restarts only the Akka backend (for demo step 3) |
