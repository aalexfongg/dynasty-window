#!/bin/sh
# Lambda handler for the analytics service. Lambda Web Adapter (the layer, via AWS_LAMBDA_EXEC_WRAPPER) runs this,
# waits for /health, then turns each Function URL request into an HTTP request to the app and streams the response back.
export PYTHONPATH="${LAMBDA_TASK_ROOT:-/var/task}"
exec python3 -m app.lambda_bootstrap
