#!/bin/bash
# Runs the checks that need no rekordbox export. Build the app first (app/build.sh), which
# leaves its compiled classes in app/build/classes. Needs a JDK and the sqlite3 command line.
#
# The other checks in this folder run against a real USB export and are started by hand;
# each file says how.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
CLASSES="$HERE/../build/classes"
[ -d "$CLASSES" ] || { echo "Missing $CLASSES. Run app/build.sh first."; exit 1; }
command -v sqlite3 >/dev/null || { echo "Missing sqlite3."; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/classes"

# Every check must compile, including the ones that need an export to run.
"${JAVAC:-javac}" -nowarn -encoding UTF-8 -cp "$CLASSES" -d "$WORK/classes" "$HERE"/*.java

java -cp "$CLASSES:$WORK/classes" PlaylistCheck "$WORK"
java -cp "$CLASSES:$WORK/classes" AnalysisCheck "$WORK"
