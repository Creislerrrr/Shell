# myShell

A small Unix shell written in Java, as a pet project.

## Run

```bash
./run.sh                 # compile and open in a new window (--here: in this terminal)
./run.sh -c "ls | wc -l" # run one line and quit
./run.sh script.sh       # run every line of a file
```

Needs Java 17 or newer (no Maven/Gradle: `run.sh` compiles with `javac`).

## Install as an app

```bash
./install.sh             # again after code changes; ./install.sh --uninstall removes it
```

Builds a jar into `~/.local/share/myshell/` and adds **myShell** to the app launcher (Super + Space on Omarchy),
which opens it in its own terminal window.

## How it works

```
src/shell/
├── Main.java              starts the shell (interactive, -c, or a script file)
├── Shell.java             the loop: prompt → read line → parse → run; variables, aliases, prompt
├── parse/                 line → structure
│   ├── Parser.java        quotes, escapes, $VAR, ~, operators → Steps
│   └── Word, Command, Pipeline, Step, SyntaxError
├── Executor.java          runs Steps: && || ;, pipes, redirections, background jobs
├── ExternalCommand.java   finds programs in $PATH
├── Running.java, Jobs.java  started pipelines and background jobs
├── Terminal.java          raw mode (stty) and Ctrl+C handling
├── LineEditor.java        arrow keys, history, editing shortcuts
├── Completer.java         Tab completion
├── FileColors.java        colours by file type (LS_COLORS)
├── look/                  the design
│   ├── Style.java         truecolor codes, palette, gradients
│   ├── Prompt.java        the two-line prompt with pills and git status
│   ├── Greeting.java      the animated startup screen
│   ├── ImageLogo.java     a picture → neon pixels, cracks, pieces, the breaking animation
│   ├── Logo.java          what a logo provides: fade-in picture + animation frames
│   ├── PixelSkull.java    the drawn orange skull
│   └── SystemInfo.java    system facts from /proc, /sys, /etc
├── History.java           ~/.myshell_history
├── Io.java                where a builtin reads/writes (terminal, file or pipe)
└── builtins/              commands the shell runs itself
    ├── Builtin.java       interface every builtin implements
    ├── Builtins.java      list of all builtins (register new ones here)
    └── alias, cd, echo, exit, export, fetch, fg, help, history, jobs, kill, pwd, source, type, unalias, unset
```

## What works

- startup screen like `fastfetch`: the skull picture `assets/skull.png` in dark red neon — it fades in, cracks,
  bursts apart and snaps back together with glowing cracks (about 2 s)
  next to OS, kernel, uptime, packages, WM, terminal, CPU, GPU, memory/disk/battery bars and a colour palette.
  `fetch` shows it again. In `~/.myshellrc`: `export MYSHELL_LOGO=~/any/picture.png` (any PNG/JPG, dark parts
  become transparent), `=orange` (the drawn angry orange skull) or `=none`;
  `export MYSHELL_GREETING=static` (no animation) or `=off`
- modern two-line prompt: coloured "pills" for directory, git status (`+` staged, `!` changed, `?` new, `⇡⇣`)
  and the exit code after an error, a line to the right side with the duration (≥ 1 s) and the clock.
  Needs a Nerd Font (Omarchy has one). `export MYSHELL_PROMPT=starship` (like Omarchy) or `=simple` switches it
- `ls` is `eza` with icons if installed (`lsa`, `lt`, `lta` too), otherwise coloured GNU `ls`
- builtins: `alias`, `cd` (also `cd -`), `echo` (`-n`), `exit [code]`, `export`, `fg`, `help`, `history`, `jobs`,
  `kill %n`, `pwd`, `source`, `type`, `unalias`, `unset`
- running any program from `$PATH` (`ls -la`, `git status`, …)
- quotes and escapes: `echo "a  b" 'no $expansion' a\ b`
- `~`, `$VAR`, `${VAR}`, `$?`, `$$`; `X=1` sets a variable, `X=1 cmd` only for that command
- redirection: `>`, `>>`, `<`, `2>`, `2>>`, `2>&1`
- pipes: `ls | grep java | wc -l` (builtins work in pipes too: `history | grep git`)
- `&&`, `||`, `;`, `# comments`
- history with ↑/↓ (saved in `~/.myshell_history`)
- Tab completion of commands and files: if several fit, the first Tab shows them, every further Tab picks the
  next one (highlighted in the list), Shift+Tab the previous one
- editing keys: ←/→, Ctrl+←/→, Home/End, Ctrl+A/E/W/U/K/L, Delete
- Ctrl+C stops the running program, not the shell; Ctrl+D quits
- background jobs: `sleep 10 &`, `jobs`, `fg`, `kill %1`
- colours by file type, like `ls --color`: directories blue, programs green, links cyan (broken ones red),
  archives red, images magenta (links are yellow instead of the usual cyan, which looks too much like blue).
  `ls`, `grep`, `diff` are coloured by default, and so is the Tab list. The colours come from `LS_COLORS` (set from `dircolors` at startup), see `FileColors.java`
- startup file `~/.myshellrc` (e.g. for aliases; `unalias ls` turns the default off)

## Roadmap (ideas, roughly from easy to hard)

- [ ] word splitting of unquoted `$VAR` (bash turns `X="a b"; ls $X` into two arguments)
- [ ] globbing: `ls *.java`
- [ ] command substitution: `echo $(date)`
- [ ] Ctrl+R: search the history
- [ ] long lines that wrap in the terminal (the line editor assumes one line)
- [ ] `if`, `for`, `while`, functions
- [ ] Ctrl+Z / `bg` (needs process groups, which Java can't set directly)
