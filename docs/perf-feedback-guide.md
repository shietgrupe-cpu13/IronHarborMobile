# Performance build: how to record and send us your data

Thank you for helping us make VERA20k faster. This guide explains how to
record performance data from a special "perf" build and how to send it to the
developers. You do not need any technical background to follow it.

## Why we are asking

Some machines run the game slower than others, and some battles slow down as
they grow. To fix that we need to see where the game spends its time on *your*
computer. The perf build writes that information to a file while you play.
Sending us that file lets us find the cause instead of guessing.

## What the perf build is

It is a normal copy of the game with one extra feature switched on: while you
play, it writes one short line of numbers to a text file for every frame. The
numbers describe how long the simulation, the drawing, pathfinding, and the
graphics processor took, plus how busy the computer was.

A few things that are worth knowing up front:

- Recording starts as soon as the game draws its first frame and runs for the
  whole session. There is no button to turn it on or off while playing.
- The numbers are only timings and counters. Nothing about your saves, your
  matches, or your computer's identity is written into the file. There is no
  personal information in it.
- The recording does not change how the game plays. Games saved with a perf
  build work everywhere else.
- The file can get large during a long match. That is expected.

## How to record

If you were given a ready-made perf build, just run it as you normally run the
game. If you build it yourself from the source, use this command in a terminal
opened in the project folder:

    cargo run --release --features perf --bin vera20k

Then play the thing that is slow. The most useful recording is one that
contains the moment you noticed the slowdown, so play that mission, skirmish,
or large battle for a minute or two and let the slow part happen. When you are
done, close the game normally so everything waiting to be written is saved to
disk.

You can record more than one session. Each run creates its own file.

## Where to find the recorded file

The file is named like this:

    perf-1712345678901234567-12345.csv

The first number is the time it was created and the second is the game's
process number, so your file name will look different. Every session makes a
new file; look for the newest one.

### The easiest way: ask the log

The game writes a line to its log that tells you the exact location of the
file. Open the log (see the next section) and look for a line that starts with:

    perf: recording to

The rest of that line is the full path to your CSV file. This is the most
reliable way to find it, no matter where the game was installed.

### Otherwise, look in the default folders

On desktop, both the log and the recorded data are placed next to wherever you
started the game from, in two subfolders:

- The data file is in a folder called **perf**.
- The log file is in a folder called **logs**, and the current log is named
  **ra2.log**.

So if you started the game from your Downloads folder, look in
`Downloads/perf/` for the CSV and `Downloads/logs/ra2.log` for the log.

On Android, the app stores both folders in its own private data area. Use the
log line described above to find the exact path, since that area is not easy
to browse from a file manager.

## What to send us

Please attach the following to your forum post or bug report:

1. **The CSV file** — the newest `perf-....csv` from the session where the
   slowdown happened. If it is large, put it in a zip archive first.
2. **The log file** — `ra2.log` from the same session. It helps us match the
   timings to what was happening in the game.
3. **A short description** in your post. The most helpful details are:
   - what you were playing (the mission or map, and roughly how many units),
   - what slowed down and when (for example, "large battles after five
     minutes"),
   - your operating system and version,
   - your CPU, graphics card, and how much memory you have,
   - which version or build of the game you were running,
   - anything unusual you did just before it slowed down.

You can include several sessions if you have them. Label each one briefly so
we know which is which.

## Where to send it

Attach the files to the forum thread for this build, or to the bug report you
are using. If the CSV is too large to attach, compress it into a zip file. If
it is still too large, let us know in the post and we will suggest a way to
transfer it.

## Frequently asked questions

**Does this record my matches or my saves?**
No. The file contains only timing numbers and counters, not the state of the
game or any personal data.

**Will a perf build play differently from the normal game?**
No. The recording only observes. It does not change the rules, the timing of
the game, or the result of a match.

**Why is there no CSV file?**
The file is created when the game draws its first in-game frame. If you only
opened the menu and closed the game, nothing was written. Start a match and
play for a little while, then check again.

**The file looks like meaningless numbers. Is that okay?**
Yes. That is exactly what we need. Please do not edit or reformat it; send it
as the game wrote it.

**Can I record more than one run?**
Yes. Each run makes a separate file. Sending several runs from the same
computer is very helpful.

**Do I need to finish the match?**
No. Close the game whenever you like after the slow moment has been recorded.
The data is written out as you play and again when the game closes.

Thank you again. Reports from many different computers are what let us find
and fix performance problems that only show up on some machines.
