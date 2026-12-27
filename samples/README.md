# Samples

`2026-01-15_logs.txt` is a **synthetic** console trace log made by `tools/gen_sample_log.py` (seeded, so it is
reproducible): an 8.5 km interval session with two pauses, heart rate from a simple model, and only the message
types TreadDash and wolf2tcx read, plus a little noise. It contains no real workout data.
`2026-01-15_expect.properties` holds the values the tests check.

```bash
python3 tools/gen_sample_log.py -o samples --expect                 # regenerate
python3 tools/gen_sample_log.py -o /tmp --date 2026-02-01 --plan long  # other plans: easy, tempo, long, walk
python3 converter/wolf2tcx.py samples/2026-01-15_logs.txt -o /tmp/out
```
