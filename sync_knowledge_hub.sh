#!/bin/bash
# Syncs Android knowledge packets (aion.knowledge.packet.v1) into the shared Git
# knowledge hub of the desktop repo: <repo>/knowledge_hub/android_outbox/.
# Way 3: GitHub sync without same Wi-Fi.
#
# Usage: sync_knowledge_hub.sh [<packets_dir>|--device] [--push]
#   (no source / --device): fetch the packets from the AION Evolution app's local
#                           bridge (http://127.0.0.1:8099/knowledge_hub/android_outbox/)
#   packets_dir           : folder with exported JSON packets (e.g. copied from phone)
#   --push                : commit and push the hub repo after copying
#
# Env overrides: KNOWLEDGE_HUB_REPO, KNOWLEDGE_HUB_BRANCH, KNOWLEDGE_HUB_WORKDIR,
#                KNOWLEDGE_HUB_DEVICE_URL
set -euo pipefail
SOURCE="--device"
PUSH=""
for arg in "$@"; do
  case "$arg" in
    --push) PUSH="--push" ;;
    --device) SOURCE="--device" ;;
    *) SOURCE="$arg" ;;
  esac
done

HUB_REPO_URL=${KNOWLEDGE_HUB_REPO:-https://github.com/Herakles5/AI-Desktop-evolution-engine.git}
HUB_BRANCH=${KNOWLEDGE_HUB_BRANCH:-aion-live-2026-12-25}
WORK=${KNOWLEDGE_HUB_WORKDIR:-/tmp/aion-knowledge-hub}
DEVICE_URL=${KNOWLEDGE_HUB_DEVICE_URL:-http://127.0.0.1:8099}
BASE_URL="$DEVICE_URL/knowledge_hub/android_outbox"

STAGING=""
if [ "$SOURCE" = "--device" ]; then
  STAGING=$(mktemp -d)
  trap 'rm -rf "$STAGING"' EXIT
  if ! curl -fsS --max-time 5 "$BASE_URL/" -o "$STAGING/index.json"; then
    echo "Android knowledge bridge not reachable at $BASE_URL/ (is AION Evolution running?)" >&2
    exit 1
  fi
  names=$(python3 - "$STAGING/index.json" <<'PY'
import json, sys
try:
    data = json.load(open(sys.argv[1], encoding='utf-8'))
except Exception:
    data = []
print("\n".join(n for n in data if isinstance(n, str) and n.endswith('.json') and '/' not in n and '..' not in n))
PY
)
  fetched=0
  while IFS= read -r name; do
    [ -n "$name" ] || continue
    if curl -fsS --max-time 10 "$BASE_URL/$name" -o "$STAGING/$name"; then
      fetched=$((fetched + 1))
    fi
  done <<< "$names"
  echo "Fetched $fetched packet(s) from device bridge $BASE_URL/"
  PACKETS_DIR="$STAGING"
else
  PACKETS_DIR=${SOURCE:?usage: sync_knowledge_hub.sh [<packets_dir>|--device] [--push]}
  if [ -d "$PACKETS_DIR" ]; then
    PACKETS_DIR=$(cd "$PACKETS_DIR" && pwd)
  fi
fi

if [ ! -d "$WORK/.git" ]; then
  git clone -q --branch "$HUB_BRANCH" --single-branch "$HUB_REPO_URL" "$WORK"
fi
cd "$WORK"
git fetch -q origin "$HUB_BRANCH"
git checkout -q -B "$HUB_BRANCH" "origin/$HUB_BRANCH"
mkdir -p knowledge_hub/android_outbox

copied=0
if [ -d "$PACKETS_DIR" ]; then
  for f in "$PACKETS_DIR"/*.json; do
    [ -e "$f" ] || continue
    name=$(basename "$f")
    if [ "$name" = "index.json" ]; then
      continue
    fi
    if [ ! -f "knowledge_hub/android_outbox/$name" ]; then
      cp "$f" "knowledge_hub/android_outbox/$name"
      copied=$((copied + 1))
    fi
  done
fi
echo "Copied $copied packet(s) into $WORK/knowledge_hub/android_outbox/"

if [ "$copied" -gt 0 ]; then
  git add knowledge_hub/android_outbox
  git -c user.name="Aion Nexus Android" -c user.email="aion@localhost" \
      commit -q -m "Android knowledge hub: $copied packet(s) from Android evolution engine"
fi
ahead=$(git rev-list --count "origin/$HUB_BRANCH..HEAD")
if [ "$PUSH" = "--push" ]; then
  if [ "$ahead" -gt 0 ]; then
    git push origin "HEAD:$HUB_BRANCH"
    echo "Pushed $ahead commit(s) to $HUB_BRANCH"
  else
    echo "Nothing to push."
  fi
else
  echo "$ahead commit(s) ready locally (use --push to upload)."
fi
