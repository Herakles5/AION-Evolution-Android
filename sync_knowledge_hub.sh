#!/bin/bash
# Syncs Android knowledge packets (aion.knowledge.packet.v1) into the shared Git
# knowledge hub of the desktop repo: <repo>/knowledge_hub/android_outbox/.
# Way 3: GitHub sync without same Wi-Fi.
#
# Usage: sync_knowledge_hub.sh <packets_dir> [--push]
#   packets_dir : folder with the JSON packets exported by the Android app,
#                 e.g. build/knowledge_hub/android_outbox (pulled from the phone)
#   --push      : commit and push the hub repo after copying
#
# Env overrides: KNOWLEDGE_HUB_REPO, KNOWLEDGE_HUB_BRANCH, KNOWLEDGE_HUB_WORKDIR
set -euo pipefail
PACKETS_DIR=${1:?usage: sync_knowledge_hub.sh <packets_dir> [--push]}
PUSH=${2:-}
if [ -d "$PACKETS_DIR" ]; then
  PACKETS_DIR=$(cd "$PACKETS_DIR" && pwd)
fi
HUB_REPO_URL=${KNOWLEDGE_HUB_REPO:-https://github.com/Herakles5/AI-Desktop-evolution-engine.git}
HUB_BRANCH=${KNOWLEDGE_HUB_BRANCH:-aion-live-2026-12-25}
WORK=${KNOWLEDGE_HUB_WORKDIR:-/tmp/aion-knowledge-hub}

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
