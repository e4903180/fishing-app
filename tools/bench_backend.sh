#!/usr/bin/env bash
# bench_backend.sh <checkout> <species.csv> <label>: start that checkout's backend, score
# testdata/study/scored with fishbench into results/<label>.jsonl, stop the backend.
set -euo pipefail
root=$PWD; species=$root/$2; label=$3; log=$root/results/backend-$label.log
( cd "$1/backend" && FISHID_LAYERS=$LAYERS FISHID_SPECIES=$species exec python -m uvicorn fishid.app:app --port 8000 ) > "$log" 2>&1 &
pid=$!
trap 'kill $pid; wait $pid || true' EXIT
for _ in $(seq 60); do curl -sf localhost:8000/health && break; sleep 1; done
# The first request loads the model, so send one unscored photo first.
first=$(find testdata/study/scored -name '*.jpg' | sort | head -1)
curl -sS --fail --max-time 900 -o /dev/null --data-binary @"$first" localhost:8000/analyze || { tail -50 "$log"; exit 1; }
tail -n +2 "$species" | cut -d, -f1 > "results/species-$label.txt"
bench/build/install/fishbench/bin/fishbench run --photos testdata/study/scored --backend http://localhost:8000 \
  --species-list "results/species-$label.txt" --out "results/$label.jsonl"
