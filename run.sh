#!/usr/bin/env bash
# Compiles the shell into out/ and starts it.
#
#   ./run.sh                 opens myShell in a NEW terminal window (like the installed app)
#   ./run.sh --here          runs it inside this terminal instead
#   ./run.sh -c "ls | wc"    runs one line here and prints the result
#   ./run.sh script.sh       runs a file here
set -e
START_DIR="$PWD" # the new window starts in the directory you ran run.sh from
cd "$(dirname "$0")"
rm -rf out
# -XDignore.symbol.file: no warning for sun.misc.Signal (used for Ctrl+C in Terminal.java)
javac -XDignore.symbol.file -d out $(find src -name '*.java')
cp assets/skull.png out/shell/look/   # the startup picture, loaded from the classpath (Greeting.java)

JAVA="$(command -v java)"
CLASSES="$PWD/out"

if [[ $# -eq 0 ]] && command -v xdg-terminal-exec >/dev/null && [[ -n $WAYLAND_DISPLAY || -n $DISPLAY ]]; then
  # setsid -f: the window keeps running on its own, this script returns immediately
  cd "$START_DIR"
  setsid -f xdg-terminal-exec --app-id=TUI.tile -e "$JAVA" -cp "$CLASSES" shell.Main >/dev/null 2>&1
  echo "myShell opened in a new window. (./run.sh --here runs it in this terminal)"
  exit 0
fi

[[ $1 == "--here" ]] && shift
cd "$START_DIR"
exec "$JAVA" -cp "$CLASSES" shell.Main "$@"
