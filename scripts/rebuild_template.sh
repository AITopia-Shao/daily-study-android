#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
JAVAC=javac; JAVA=java
if [[ -n "${JAVA_HOME:-}" ]]; then JAVAC="$JAVA_HOME/bin/javac"; JAVA="$JAVA_HOME/bin/java"; fi
python3 scripts/create_template.py "$TMP/raw.xlsx"
"$JAVAC" --release 17 -encoding UTF-8 -d "$TMP" app/src/main/java/cn/study/offline/WorkbookCodec.java scripts/TemplateSmoke.java
"$JAVA" -cp "$TMP" cn.study.offline.TemplateSmoke "$TMP/raw.xlsx" "${1:-app/src/main/assets/starter.xlsx}"
