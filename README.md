# Claude To-dos

Tablet app (Lenovo Tab 11) that lists the Claude threads Andrew said "add to to-do list" in.
Tap a thread to open it in Claude (Remote Control link). Tap Done to remove it.

- The list lives on the Mac: `~/Library/Application Support/PinShot/todos.json`, written by the
  `tablet-todo` skill (vault `Skills/tablet-todo`).
- PinShot serves it on Bonjour `_cltodo-mac._tcp` (`TodoServer` in PinShot `main.swift`).
- Frames: `PSNP` + 8-byte big-endian length + JSON. Request `{"op":"list"}` or `{"op":"done","id":...}`,
  reply is the list.
- Signed with the shared Pen Snap key (git-ignored copy in this folder).
- Updates: in-app "Install update" reads `dist/update.json` here. Ship = bump versionCode, build, copy APK to `dist/ClaudeTodos-v<code>.apk` (remove old), update `update.json`, push to main.

Build: `JAVA_HOME=/opt/homebrew/opt/openjdk@17 gradle assembleRelease`
