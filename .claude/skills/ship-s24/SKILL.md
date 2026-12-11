---
name: ship-s24
description: Ship the current Slabless work - commit, run the tests, push to main and install the test build on the owner's S24. Use when the owner says to ship it, or when a piece of work is done and has to go onto the phone.
---

Work in `D:/Slabless-ui` (branch `ui/floating-bar`).

1. Update `PENDING.md` (and `CLAUDE.md` if behaviour changed) for this change. Remove scratch tests (`Zz*.kt`).
2. Commit only this work's files with a clear message, ending with the attribution lines from the system reminder.
3. Run `python -u scripts/ship.py` in the background. It runs the tests, builds, pushes to main and installs on the S24
   only. It stops before pushing if a test fails for any reason other than the known Windows ones.
4. Report what it printed: pushed commit, installed or not, anything that stopped it. Fix a stop and run it again;
   never work around it with a direct push or install.
