#!/bin/bash
# Baut die App inklusive nativer llama.cpp-Engine (lib/arm64-v8a/*.so).
set -euo pipefail
P=$(cd "$(dirname "$0")" && pwd)
ENGINE=${ENGINE_DIR:-/root/.buddy/onphone/engine}
SKILL=/root/.agents/skills/android-app
KEYDIR=$HOME/.buddy/keys

bash "$SKILL/build-apk.sh" "$P"

python3 - "$P/build/aligned.apk" "$P/build/withlibs.apk" "$ENGINE" <<'EOF'
import sys, zipfile, os
src, dst, engine = sys.argv[1:]
libs = [("libllama-server.so", os.path.join(engine, "bin", "llama-server"))]
libdir = os.path.join(engine, "lib")
for name in sorted(os.listdir(libdir)):
    if name.endswith(".so"):
        libs.append((name, os.path.join(libdir, name)))
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w") as zout:
    for info in zin.infolist():
        out = zipfile.ZipInfo(info.filename, date_time=info.date_time)
        out.compress_type = info.compress_type
        out.external_attr = info.external_attr
        if out.compress_type == zipfile.ZIP_STORED:
            start = zout.fp.tell() + 30 + len(out.filename.encode())
            out.extra = b"\0" * ((-start) % 4)
        zout.writestr(out, zin.read(info.filename))
    for name, path in libs:
        out = zipfile.ZipInfo("lib/arm64-v8a/" + name, date_time=(2026, 1, 1, 0, 0, 0))
        out.compress_type = zipfile.ZIP_DEFLATED
        out.external_attr = 0o100644 << 16
        with open(path, "rb") as f:
            zout.writestr(out, f.read())
EOF

apksigner sign --ks "$KEYDIR/apps.jks" --ks-key-alias apps --ks-pass "file:$KEYDIR/password" \
  --out "$P/build/app.apk" "$P/build/withlibs.apk"
apksigner verify "$P/build/app.apk"
echo "Built $P/build/app.apk with native engine"
