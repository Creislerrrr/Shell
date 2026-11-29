# myShell

A Unix shell written in Java from scratch, as a pet project: pipes, redirection, background jobs,
line editing with Tab completion, a modern prompt and an animated neon skull on startup.

## Quick start

```bash
./run.sh                 # compile and open myShell in a new terminal window
./run.sh --here          # … or run it inside the current terminal
./run.sh -c "ls | wc -l" # run one line and quit
./run.sh script.sh       # run every line of a file
```

Install it as an app (a jar in `~/.local/share/myshell/` plus an entry in the app launcher):

```bash
./install.sh             # run again after changing the code
./install.sh --uninstall # remove it
```

### Requirements

- **Linux** and **Java 22+** (no Maven/Gradle; the scripts compile with `javac`)
- a terminal with **truecolor** and a **Nerd Font** for the icons (foot, kitty, alacritty, ghostty, …)
- optional: `eza` (nicer `ls`), `starship` (alternative prompt), `dircolors`, `lspci`, `git`

## Features

**Commands**
- runs any program from `$PATH`, plus builtins: `alias`, `cd` (`cd -`), `echo` (`-n`), `exit [code]`, `export`,
  `fetch`, `fg`, `help`, `history`, `jobs`, `kill %n`, `pwd`, `source`, `type`, `unalias`, `unset`
- quotes and escapes: `echo "a  b" 'no $expansion' a\ b`
- variables: `$VAR`, `${VAR}`, `$?`, `$$`, `~`; `X=1` sets a variable, `X=1 cmd` only for that command
- pipes: `ls | grep java | wc -l` (builtins work in pipes too: `history | grep git`)
- redirection: `>`, `>>`, `<`, `2>`, `2>>`, `2>&1`
- chaining: `&&`, `||`, `;` and `# comments`
- background jobs: `sleep 10 &`, `jobs`, `fg`, `kill %1`
- Ctrl+C stops the running program, not the shell; Ctrl+D quits

**Editing**
- history with ↑/↓, saved in `~/.myshell_history`
- Tab completes commands and files; if several fit, the first Tab lists them and every further Tab picks the
  next one (highlighted), Shift+Tab goes back
- ←/→, Ctrl+←/→, Home/End, Delete, Ctrl+A/E (start/end), Ctrl+W/U/K (delete word/before/after), Ctrl+L (clear)

**Look**
- **prompt** on two lines: coloured pills for the folder, the git status (`+` staged, `!` changed, `?` new,
  `⇡⇣` ahead/behind) and the exit code after an error; on the right the duration of slow commands and the clock
- **colours by file type**, like `ls --color`: folders blue, programs green, links yellow, archives red,
  images magenta — in `ls` and in the Tab list. `ls` is `eza` with icons if it's installed
- **startup screen** like `fastfetch`: a skull in dark red neon that fades in, cracks, bursts apart and snaps
  back together — next to OS, kernel, uptime, packages, CPU, GPU, memory/disk/battery bars and more.
  It adapts to the window: side by side when wide, the skull on top when narrow. `fetch` shows it again.

## Configuration

Put settings into `~/.myshellrc` — it runs at every start, like `.bashrc`:

```bash
alias gs='git status'
export MYSHELL_PROMPT=modern       # modern (default) | starship | simple
export MYSHELL_GREETING=animated   # animated (default) | static | off
export MYSHELL_LOGO=~/pic.png      # any PNG/JPG (dark parts become transparent) | orange | none
export LS_COLORS="di=01;33"        # change the file colours (here: folders yellow)
unalias ls                         # plain ls instead of eza
```

## How it works

One round of the loop: **read** a line (`LineEditor`) → **parse** it into steps (`Parser`) → **run** them
(`Executor`): builtins directly in Java, everything else as a child process.

```
src/shell/
├── Main.java              entry point: interactive, -c, or a script file
├── Shell.java             the loop and the state: variables, aliases, prompt choice
├── parse/                 a line → Steps (Pipelines of Commands made of Words)
│   └── Parser.java        quotes, escapes, $VAR, ~, operators
├── Executor.java          && || ;, pipes, redirection, background jobs
├── ExternalCommand.java   finds programs in $PATH
├── Running.java, Jobs.java  started pipelines and background jobs
├── Terminal.java          raw mode (via stty) and Ctrl+C handling
├── LineEditor.java        keys, history, the Tab menu
├── Completer.java         what Tab can complete to
├── History.java           ~/.myshell_history
├── FileColors.java        colours by file type (LS_COLORS)
├── Io.java                where a builtin reads and writes (terminal, file or pipe)
├── look/                  the design
│   ├── Style.java         truecolor codes, palette, gradients
│   ├── Prompt.java        the two-line prompt and git status
│   ├── Greeting.java      the startup screen and its layout
│   ├── Logo.java          what a logo provides: fade-in picture + animation frames
│   ├── ImageLogo.java     picture → neon pixels, cracks, pieces, the breaking animation
│   ├── PixelSkull.java    the hand-drawn orange skull
│   └── SystemInfo.java    system facts from /proc, /sys and /etc
└── builtins/              one class per builtin; register new ones in Builtins.java
assets/
├── skull.png              the startup picture
└── myshell.svg            the app icon
```

A few tricks worth knowing:
- **Pixels in a terminal:** a text cell is twice as high as wide, so `▀` with a text colour (upper pixel) and a
  background colour (lower pixel) draws two square pixels per cell.
- **Pipes:** each program's output is a Java stream; small "pump" threads copy it into the next program.
- **Ctrl+C:** the shell ignores the signal itself (`sun.misc.Signal`), so only the running program stops.

## Roadmap

- [ ] word splitting of unquoted `$VAR` (`X="a b"; ls $X` → two arguments)
- [ ] globbing: `ls *.java`
- [ ] command substitution: `echo $(date)`
- [ ] Ctrl+R: search the history
- [ ] lines longer than the terminal width (the line editor assumes one line)
- [ ] `if`, `for`, `while`, functions
- [ ] Ctrl+Z / `bg` (needs process groups, which Java can't set directly)
