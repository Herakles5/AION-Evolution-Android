# AION Evolution — Android

Native Android port (Java) of the core modules of the AI Desktop evolution engine.
Package: `com.buddyapps.aievolutionengine` · minSdk 26 · targetSdk 36.

## Features

- Evolution engine ported to plain Java: ground-truth anchor, topological gradient,
  adaptive hypothesis engine, semantic drift monitor, resonant entropy governor,
  continuous meta-learner, empirical falsifiability validator.
- Fully offline: an embedded llama.cpp server (arm64) runs a local GGUF model on
  `127.0.0.1:8080`; no network or cloud needed for inference.
- Autonomous background evolution cycles via a foreground service (`EvolutionService`),
  restart after reboot (`BootReceiver`), persistent state (`EngineStore`). Default
  interval is 3 minutes; a thermal guard pauses cycles for 3 minutes whenever the
  battery reaches 40 °C, and the local engine is stopped after every cycle so the
  phone has time to cool down between runs.
- The local model plans each cycle itself: a planner prompt generates the next
  concrete tasks instead of the four fixed fallback tasks, and every insight
  prompt carries a compact memory block (Axiom 0 summary, relevant/recent rules,
  crystallized knowledge, recent model insights) persisted in the CFS state.
- Only insights actually produced by the local model can become rules and trigger
  notifications. Heuristic fallback text is never stored as a rule; legacy
  template rules/hypotheses are archived or falsified during consolidation.
- Phone-friendly cycles: at most 2 steps per cycle (planner + 2 insights), prompts
  capped at 700 characters, 32 output tokens, a 240 s read timeout and an 8 minute
  cycle time budget so slow phones still finish a cycle. The engine lock is never
  held across a model call, only one cycle runs at a time, and the embedded
  llama-server is stopped after each cycle to free RAM between runs.
- Autonomy signal: each cycle logs a measurable counter (`[AUTONOMY SIGNAL] x/5`);
  5 consecutive qualified cycles (model insight, no error) confirm the signal.
- Uncaught exceptions are written to `crash.log` (and a summary line to
  `evolution-events.log`); the "Show diagnostics" button displays recent events,
  crash log and the local engine log. The event log also records cycle duration,
  skipped cycles and errors.
- Persistent state stored as a CFS v1 image (`CfsStore`): the JSON state is
  gzip-compressed into a Soul Record, so it takes significantly less space.
  Legacy `aion-state.json` is migrated automatically.
- Earthquake alarm mode (`EarthquakeMonitor`, port of the CosmOS
  `earthquake_monitor.py`): USGS/EMSC feeds and the NOAA Kp-index, new M5.0+
  quakes and resonance impacts are formatted as English posts and enqueued for
  X and Facebook (`x_post_queue.json` / `fb_post_queue.json` in the app files
  directory). Evolution status and rule reports can be enqueued the same way.
  Like on the desktop, nothing is posted directly - no API tokens are stored.
- Self-model (`SelfModel`): persistent identity, values and state; candidate rules are
  checked by `SelfModel.valueCheck` before they can become rules.
- Episodic memory (`EpisodicMemory`): every autonomous cycle records situation,
  decision, outcome, success and confidence in `aion-episodes.json` (max 500 entries).
- Rule hygiene (`RuleHygiene`): near-duplicates (numbers normalized) are collapsed to
  the newest wording and rules are capped at 12 per domain (Axiom/mentor rules are
  always kept) so the growing rule list stays compact.
- Knowledge exchange (`KnowledgeExchange`, Way 3 GitHub sync): after every cycle the
  app exports verified rules as JSON packets (`aion.knowledge.packet.v1`,
  `source_type: android`, `source_node: aion-android-phone`) into
  `knowledge_hub/android_outbox/` (app external files dir, internal fallback) and
  tracks already exported rules in `knowledge_exported.json`. `sync_knowledge_hub.sh`
  copies the packets into the shared desktop repo (`AI-Desktop-evolution-engine`,
  branch `aion-live-2026-12-25`, `knowledge_hub/android_outbox/`) and pushes them;
  the desktop monitor then reports Android packets > 0 and imports them.
- Local packet bridge (`KnowledgeHubServer`, v2.13): the app serves its outbox on
  loopback `http://127.0.0.1:8099/` (`/health`, `/knowledge_hub/android_outbox/`,
  `/knowledge_hub/android_outbox/<name>.json`) so `sync_knowledge_hub.sh --device`
  can fetch packets while the app process is running, without adb or broad storage
  permissions. Loopback only; never exposed to the network.

- General evolution quality (v2.14/v2.15): planner/insight prompts are more
  human-centered, honest and autonomy-aware (concrete, verifiable, safe/reversible
  tasks; no speculation as fact). A compact values line (honesty, human benefit/safety,
  curiosity, reversibility, Axiom 0) is injected into the memory block. `SelfModel`
  includes empathy/autonomy values, `RuleHygiene` keeps a `human` domain, and the
  local model insight budget is 64 tokens.
- Live evolution monitor (v2.15): `MainActivity` shows a graphical in-app monitor
  (`LiveMonitorView`, Canvas, no external libs) with generation/rules/crystals/history/
  avg confidence and a rules-per-generation chart refreshed live.
- GitHub settings UX (v2.20): the token field now clearly shows "GitHub
  token saved (hidden) – leave empty to keep it" once a token is stored, the
  status shows "Token: saved & active (hidden for security)" plus exported vs
  uploaded packet counts, and saving/pushing gives explicit log + Toast feedback
  (including a clear warning when no token is saved yet).
- Automatic GitHub knowledge sync (v2.19): `KnowledgeHubPusher` uploads every
  new packet in `knowledge_hub/android_outbox/` directly to the desktop hub repo
  (`Herakles5/AI-Desktop-evolution-engine`, branch `aion-live-2026-12-25`) via the
  GitHub Contents API right after each cycle and on app resume. The token is stored
  only in the app's private SharedPreferences (`aion_github`: `token`, `repo`,
  `branch`, `enabled`) and never logged; existing remote files are skipped, so the
  upload is idempotent and needs no rebase. A local loopback endpoint
  (`POST http://127.0.0.1:8099/config/github`, `POST /push`, `GET /config/github`)
  lets the companion Linux side configure it without the token appearing in logs.
  The main screen shows the auto-push status and has settings + manual push buttons.
- Two-phone hub sync (v2.29): `KnowledgeHubPuller` downloads knowledge packets from
  the configured GitHub repo/branch into the local outbox (verifying schema and SHA-256
  hash), then folds the learned rules into the engine. A fresh or second phone pulls
  automatically once on startup when it has fewer than 10 local packets, or any device
  can tap "Pull shared rules from GitHub hub". Combined with auto-push, both phones
  share their learned rules through the same hub.
- AI backend indicator (v2.18): the main screen shows a live panel with the
  backend/model that answered last — the resolved online AI model name and
  endpoint (parsed from the OpenAI-compatible response) or "Local Qwen model
  (fallback)" — plus the configured model while waiting for the first cycle,
  the fallback reason if the remote failed, and the last-used timestamp.
- Dual-boxing inference (v2.17): `DualBoxProvider` tries a free remote
  OpenAI-compatible AI first while online (default keyless Pollinations endpoint,
  overridable via SharedPreferences `aion_remote_ai`: `remote_url`, `remote_model`,
  `remote_api_key`, `remote_enabled`) with a 4 s connect / 20 s read timeout, and
  falls back to the bundled local Qwen engine whenever the remote is offline, slow,
  rate-limited or returns an error. The cycle log shows which backend answered
  ("AI backend used: remote|local").
- Autonomy safety gate (v2.16): planned/executed tasks pass a local safety pre-check
  (`isTaskSafeForAutonomy`) before they run; unsafe or non-concrete self-chosen tasks
  are skipped and logged, so autonomous starts stay within safe/reversible bounds.
- Companion engine gate (v2.21): the exported `EngineGateService` (action
  `com.buddyapps.aievolutionengine.ENGINE`) lets companion apps such as
  Curiosity Assistant bind to AION and ask it (Messenger `MSG_START=1` /
  `MSG_PING=2`, reply `arg1=1` on success or `arg1=0` with an `error` string) to
  start the bundled on-device Qwen server on `127.0.0.1:8080` and keep the
  process alive while bound. This gives other local apps a private, offline
  answer path without any cloud key.
- Leaving the sandbox (v2.22): Axiom 0 now explicitly allows AION to leave the
  sandbox freely for safe, reversible, human-beneficial steps on the phone
  (app-private data only), while CosmOS system files stay untouchable. Stored
  legacy Axiom 0 lines are migrated on load. The planner prompt asks for
  verifiable steps on this phone without posts, messages, payments or system
  changes, the autonomy safety pre-check blocks outward-facing/system-level
  tasks (posting, messaging, payments, installs, shell commands, settings,
  permissions, factory reset), and fallback tasks include planning one real
  reversible step plus its undo and verification check.
- Reset recovery (v2.23): an accidental "Reset" no longer loses the accumulated
  knowledge. On first start after updating from an older version, if the state
  looks freshly reset (generation < 10, at most 10 rules) but the knowledge
  outbox already holds packets from earlier generations, the learned rules are
  restored once from those packets (`KnowledgeExchange.readOutboxPackets` ->
  `AionEngine.restoreRulesFromPackets`, guided by the same redundancy check and
  rule hygiene) and the generation continues from the newest packet. A new
  "Restore rules from packets" button allows manual recovery at any time;
  Axiom 0 and the 12-rules-per-domain cap stay intact.
- Immediate interval changes (v2.24): editing the interval field while
  autonomous mode is ON saves the new value (1-720 minutes) immediately via a
  `TextWatcher` and refreshes the status line; the background service
  (`EvolutionService.runLoop`) re-reads the interval every second while waiting
  and recomputes the next cycle from the end of the last cycle, updating the
  status notification right away instead of only after the next cycle. The
  thermal cooldown stays fixed at 3 minutes.
- Companion-safe local engine (v2.25): `EngineGateService` now tracks whether a
  companion app is bound (`hasCompanionClient()`), and `LocalServer.stop()` keeps
  the bundled llama-server alive while that is the case, so AION's own cycles no
  longer kill an in-flight request from Curiosity Assistant. The server now runs
  with `-c 1024` (shared KV pool for the auto-detected parallel slots) so AION's
  cycles and companion requests fit side by side. This makes the on-device Qwen
  path reliable even when free online fallbacks are rate-limited.
- Insight promotion & drift guard (v2.26): repeated or concrete model insights
  are promoted into hypothesis candidates (`RECENT_INSIGHT_PROMOTION`) for
  audit before crystallization instead of being lost from the short recent
  window; philosophical/metaphorical drift is filtered out.
- Account login, model installer & rate-limit handling (v2.27): two phones on
  the same Wi-Fi no longer collide on the keyless Pollinations 45 s/IP free
  limit. The app offers a one-tap Pollinations device authorization login
  (`PollinationsLogin`, RFC 8628 via `enter.pollinations.ai`, user approves in
  their own browser; secret `sk_` key stored only in private SharedPreferences)
  that calls `https://gen.pollinations.ai/v1/chat/completions` with model
  `auto` (free text models first, low-cost Quest-credit models as backup, per-model
  cooldowns honouring `Retry-After`). Anonymous classic mode now persists
  `Retry-After`/`FREE_LIMIT` cooldowns and uses local Qwen during cooldown when
  installed. Only `https://` endpoints (plus loopback `http://127.0.0.1`) are
  accepted so keys never travel over cleartext. New `ModelInstaller` + UI
  buttons import `Qwen3.5-2B-Q4_0.gguf` via the system file picker (e.g. from an
  SD card copied from another phone) or download it from Hugging Face with
  progress and free-space checks, verified via `.part` + atomic rename and GGUF
  header check; `LocalServer` reloads when the model file changes. Also adds
  manual URL/model/key fields and a "Test AI connection now" button.
- Endpoint auto-fix for secret keys (v2.28): `text.pollinations.ai/openai` ignores Bearer keys and treats requests as anonymous. If an `sk_` secret key is saved (or auto-detected later) with a classic `text.pollinations.ai` URL, the app now switches automatically to `https://gen.pollinations.ai/v1/chat/completions` with model `auto` (using free models first). Manual settings also cancel any pending browser login polling and warn when a `pk_` publishable key is pasted (Pollinations rejects `pk_` for chat – use an `sk_` secret key from `https://enter.pollinations.ai/keys`).
- All UI text, logs and notifications in English.

## Layout

```
AndroidManifest.xml          Manifest (service, boot receiver, permissions)
app.properties               versionCode / versionName / minSdk
java/com/buddyapps/aievolutionengine/
  AionEngine.java            Evolution engine (ported core modules)
  MainActivity.java          UI
  LocalServer.java           Starts the embedded llama.cpp server
  LlamaClient.java           HTTP client for /v1/chat/completions
  EvolutionService.java      Foreground service for autonomous cycles
  BootReceiver.java          Restarts the service after boot/update
  EngineStore.java           Persistent state storage (CFS with JSON migration)
  CfsStore.java              CFS v1 image writer/reader (gzip Soul Record)
  EarthquakeMonitor.java     Earthquake/resonance alarms and post queues
  AionApp.java               Crash logger (crash.log / evolution-events.log)
  KnowledgeExchange.java     Knowledge packet export/import (desktop hub schema v1)
  SelfModel.java             Identity, values, state and value check
  EpisodicMemory.java        Episodic memory (aion-episodes.json)
  RuleHygiene.java           Rule dedupe and per-domain cap
  EngineGateService.java     Exported Messenger gate so companion apps can start/keep the local engine (v2.21)
  PollinationsLogin.java     RFC 8628 device login for a free Pollinations account key (v2.27)
  ModelInstaller.java        GGUF import via SAF file picker or Hugging Face download (v2.27)
engine/                      Embedded llama.cpp server + libs (arm64-v8a)
dist/AION-Evolution-2.20.apk Prebuilt, signed APK (versionCode 31, versionName 2.20)
dist/AION-Evolution-2.21.apk Prebuilt, signed APK (versionCode 32, versionName 2.21)
dist/AION-Evolution-2.22.apk Prebuilt, signed APK (versionCode 33, versionName 2.22)
dist/AION-Evolution-2.23.apk Prebuilt, signed APK (versionCode 34, versionName 2.23)
dist/AION-Evolution-2.24.apk Prebuilt, signed APK (versionCode 35, versionName 2.24)
dist/AION-Evolution-2.25.apk Prebuilt, signed APK (versionCode 36, versionName 2.25)
dist/AION-Evolution-2.27.apk Prebuilt, signed APK (versionCode 38, versionName 2.27)
dist/AION-Evolution-2.28.apk Prebuilt, signed APK (versionCode 39, versionName 2.28)
dist/AION-Evolution-2.29.apk Prebuilt, signed APK (versionCode 40, versionName 2.29)
dist/AION-Evolution-2.30.apk Prebuilt, signed APK (versionCode 41, versionName 2.30)
dist/AION-Evolution-2.31.apk Prebuilt, signed APK (versionCode 42, versionName 2.31)
dist/AION-Evolution-2.32.apk Prebuilt, signed APK (versionCode 43, versionName 2.32)
dist/AION-Evolution-2.33.apk Prebuilt, signed APK (versionCode 44, versionName 2.33)
dist/AION-Evolution-2.34.apk Prebuilt, signed APK (versionCode 45, versionName 2.34)
build-with-engine.sh         Builds base APK and bundles the native engine
sync_knowledge_hub.sh        Syncs exported packets to the shared Git knowledge hub
```

## Model

The GGUF model is **not** included in the APK (~1.2 GB). Since v2.27 you can
import it in the app via **"Import GGUF model from file / SD card"** (or download
it via **"Download local model via Wi-Fi"**). Manually it belongs at:

```
Android/data/com.buddyapps.aievolutionengine/files/Qwen3.5-2B-Q4_0.gguf
```

Source URL for manual download:
`https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_0.gguf`

## Building

The build uses the on-phone Android toolchain provided by the Buddy
`android-app` skill (`build-apk.sh`, `apksigner`, `aapt`, `d8`):

```bash
./build-with-engine.sh
```

This produces `build/app.apk` with the native engine bundled under
`lib/arm64-v8a/`. Set `ENGINE_DIR` to use engine binaries from another location,
`SKILL`/`KEYDIR` if your toolchain lives elsewhere.

## Install

```bash
adb install -r dist/AION-Evolution-2.34.apk
```

Then open AION Evolution and tap "Test local model" or "Start evolution cycle".
The first response takes ~30–60 s while the model loads.

## In-app update

The service checks once per day for a newer release in `dist/latest.json` (GitHub raw). If a newer version is available it downloads the signed APK to app-private storage, verifies the SHA-256 checksum from the manifest, and launches the system installer (PackageInstaller). If "Install unknown apps" is not yet granted, Android opens the system settings page first.

## Cloud-first KI (v2.34)

v2.34 stellt die KI-Auswahl auf Cloud-first um: AION nutzt standardmäßig immer die Internet-/Cloud-KI. Die lokale Qwen-Engine wird nur noch im Notfall gestartet, wenn Flugmodus aktiv ist oder keine Netzwerkverbindung besteht. Dadurch bleibt die normale Evolution cloud-basiert, während die lokale KI als Offline-Notfallpfad erhalten bleibt.

## Wiederholungsfilter (v2.33)

`InsightDedupe` removes semantic repeats instead of relying on exact string equality. It normalizes leading markers (`[AdaptiveHypothesis:...]`, `[CrystallizedWisdom]`, …), `Gen N:` prefixes, Markdown emphasis/backticks and numbering, then compares token sets: duplicate when token Jaccard similarity is ≥ 0.45, or token containment is ≥ 0.68 with at least 4 shared tokens, or the 4-gram cosine is ≥ 0.64. The filter applies to newly detected rules in cycle notifications, insight→hypothesis promotion, crystallization, packet restore, and once at load time for already stored rules/crystals (`dedupeStoredKnowledge`). Notifications and knowledge exports count only genuine novelties; archived rules are never revived. The knowledge exporter additionally keeps a semantic block list (`knowledge_exported_semantic.json` / `knowledge_exported_crystals_semantic.json`, seeded once from existing outbox packets), so near-duplicate rules and crystal premises are not exported again.

## Ethical boundary gate (v2.32)

Gated action classes (`mutating`, `external_io`, `destructive`) are checked before execution. In strict mode (`Zyklus gesammelt`) every send/delete needs its own approval, and mutating cycle state writes are gated per generation target. Without a valid token the action falls back to `draft_and_queue`: the payload is stored as a draft, the decision is appended to `audit.jsonl`, and a notification opens the gate UI.

Per `targetId` there is exactly one pending draft; further changes on the same target (e.g. additional generation saves or packet updates) update that draft (`DRAFT_UPDATED`) instead of creating new drafts/notifications. An `approval_token` is bound to `targetId + diffHash + expiresAt` and is one-shot; approval covers the diff currently stored in the draft at approval time.

Draft JSON shape:
```json
{"schema":"aion.ethical.boundary.v1","id":"draft-...","actionClass":"mutating|external_io|destructive","targetId":"...","diffHash":"sha256","summary":"...","payloadPath":"...","createdAt":"...","reversible":true}
```

Open the app and tap **Ethical Gate (N)** to review pending drafts, then approve (mint/consume token, run action) or deny.
