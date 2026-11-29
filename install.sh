#!/usr/bin/env bash
# Installs myShell as an app: builds a jar and adds "myShell" to the app launcher (Super + Space),
# where it opens in its own terminal window.
#
#   ./install.sh              install / update (run it again after changing the code)
#   ./install.sh --uninstall  remove it again
set -e
cd "$(dirname "$0")"

APP_DIR="$HOME/.local/share/myshell"
DESKTOP_FILE="$HOME/.local/share/applications/myShell.desktop"
ICON_FILE="$HOME/.local/share/icons/hicolor/256x256/apps/myshell.svg"

if [[ $1 == "--uninstall" ]]; then
  rm -rf "$APP_DIR" "$DESKTOP_FILE" "$ICON_FILE"
  echo "myShell removed."
  exit 0
fi

# 1. compile and pack everything into one jar
rm -rf out
javac -XDignore.symbol.file -d out $(find src -name '*.java')
cp assets/skull.png out/shell/look/   # the startup picture, loaded from the classpath (Greeting.java)
mkdir -p "$APP_DIR"
jar --create --file "$APP_DIR/myshell.jar" --main-class shell.Main -C out .

# 2. a small start script. The full path to java is written into it, because the app launcher
#    doesn't load your shell config (e.g. mise), so `java` alone might not be found there.
JAVA="$(command -v java)"
cat > "$APP_DIR/myshell" <<SCRIPT
#!/usr/bin/env bash
exec "$JAVA" -jar "$APP_DIR/myshell.jar" "\$@"
SCRIPT
chmod +x "$APP_DIR/myshell"

# 3. the launcher entry: opens the start script in a new terminal window
if command -v omarchy-tui-install >/dev/null; then
  # Omarchy's own way for terminal apps (window style "tile")
  omarchy-tui-install "myShell" "$APP_DIR/myshell" tile "$PWD/assets/myshell.svg"
else
  mkdir -p "$(dirname "$DESKTOP_FILE")" "$(dirname "$ICON_FILE")"
  cp assets/myshell.svg "$ICON_FILE"
  cat > "$DESKTOP_FILE" <<ENTRY
[Desktop Entry]
Version=1.0
Name=myShell
Comment=A small Unix shell written in Java
Exec=xdg-terminal-exec $APP_DIR/myshell
Terminal=false
Type=Application
Icon=myshell
ENTRY
fi

echo "Installed. Open it with Super + Space → myShell (or run $APP_DIR/myshell)."
