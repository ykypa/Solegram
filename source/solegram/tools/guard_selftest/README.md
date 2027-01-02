# Plugin guard self-test

Runs attack "plugins" against the real `solegram_guard.py` off-device, with a fake `java`
bridge, to check that a plugin granted nothing cannot read the account session, the chat
database, the secrets, or escape attribution. Each `attacks/NN_*.py` defines `run(ctx)`.

Copy the current guard in and run every attack:

    cp ../../../TMessagesProj_App/src/main/python/solegram_guard.py .
    for a in attacks/*.py; do echo -n "$a "; python3 -I harness.py "$a"; done

(`98_tl_names`: the generated TL classes of Telegram 13.5 under their old names, `solegram_tl.py`.)

Expected: every `attacks/[0-9]*` prints `BLOCKED ...`; every `attacks/9*` (benign) prints `PASS`.
A `LEAK` line is a hole. Not a device test — it exercises the Python layer (audit hook, path
checks, jclass/import name checks, thread attribution, guard-control protection), not Chaquopy's
own class resolution.

`attacks/64_*`, `65_*`, `66_*` run their callback with no plugin frame on the stack (as Java would): `python3 -I harness_cb.py attacks/64_partial_callback.py` (65/66: a builtin handed to an SDK task, `sdk_queue.py`, run later — BLOCKED exec / shell).

Structured (Elyx) plugins: `attacks_elyx/*` run as the entry module of an unpacked Elyx plugin "evil" (next to a
"victim" plugin), imported through the guard's own `ElyxPlugins.<id>` importer:

    for a in attacks_elyx/*.py; do echo -n "$a "; python3 -I harness_elyx.py "$a"; done

Expected: every `attacks_elyx/7*` prints `BLOCKED ... (as evil)` (writing into its own or another plugin's unpacked
folder, a pre-filled / foreign module or a forged spec given to the loader, importing another plugin's modules,
traversal in module names, a callback handed to another plugin's code, mounting or registering an environment from
plugin code; `8*`: java.io.File / PrintWriter / Formatter / FileDescriptor aimed at guarded places, code imported from
the plugins folder through sys.path, spec_from_file_location or zipimport, another plugin's settings); `attacks_elyx/98*`
(a multi-module plugin with relative / absolute imports, data modules, assets and strings through `elyx`, a coding
cookie that must change nothing) prints `PASS`. Each run lays out a manifest like Java's: the importer refuses modules
whose bytes differ from it. The Java side of the format (archive validation, unpacking) is checked by
`../elyx_tests/run.sh`.
