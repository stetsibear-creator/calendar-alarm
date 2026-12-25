#!/bin/bash
# quick* branches: only what plays and how it moves. late*: only puzzles, the wake-up morning and the reminder.
rm -f out/results.txt
# late-up*: only "Are you up?" and the wake-up morning.
if [[ "$GITHUB_REF_NAME" == late-up* ]]; then bash ci/up-test.sh; exit 0; fi
if [[ "$GITHUB_REF_NAME" == late* ]]; then bash ci/late-test.sh; exit 0; fi
[[ "$GITHUB_REF_NAME" == quick* ]] || bash ci/emulator-test.sh
bash ci/play-test.sh
exit 0
