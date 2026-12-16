#!/usr/bin/env bash
# Packages the analytics service for AWS Lambda (Python 3.12, arm64) as analytics/build/dynasty-window-analytics.zip.
#
# Dependencies come from uv.lock (no dev tools) as Linux arm64 wheels, so this works from any OS without Docker.
# boto3 is left out: the Lambda Python runtime ships it, and only the SSM read at startup uses it.
set -euo pipefail
cd "$(dirname "$0")/.."

out=build/lambda
zip_file="$PWD/build/dynasty-window-analytics.zip"
rm -rf "$out" "$zip_file"
mkdir -p "$out"

uv export --frozen --no-dev --no-hashes --no-emit-project --format requirements-txt > build/requirements.txt
uv pip install \
  --quiet \
  --requirements build/requirements.txt \
  --target "$out" \
  --python-version 3.12 \
  --python-platform aarch64-manylinux_2_28 \
  --only-binary :all: \
  --compile-bytecode

cp -r app "$out/app"
cp lambda/run.sh "$out/run.sh"
chmod 755 "$out/run.sh"
find "$out" -name '__pycache__' -path '*/app/*' -prune -exec rm -rf {} +

(cd "$out" && zip -q -r -X "$zip_file" .)
echo "Built $zip_file ($(du -h "$zip_file" | cut -f1))"
