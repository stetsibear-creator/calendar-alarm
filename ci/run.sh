#!/bin/bash
# quick* branches: only what plays and how it moves. Others: the whole core first.
rm -f out/results.txt
[[ "$GITHUB_REF_NAME" == quick* ]] || bash ci/emulator-test.sh
bash ci/play-test.sh
exit 0
