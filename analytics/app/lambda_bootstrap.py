"""Starts the analytics service inside AWS Lambda, behind Lambda Web Adapter.

Lambda can't put a SecureString into an environment variable, so the function gets parameter
*names* and this reads their values from SSM Parameter Store at cold start, before the app reads
its settings:

- ``ANTHROPIC_API_KEY_PARAMETER`` -> ``ANTHROPIC_API_KEY``. Optional: if the parameter doesn't
  exist, the assistant stays off (``/assistant/status`` says so and the UI hides the button), like
  running locally without a key.
- ``LEAGUE_API_URL_PARAMETER`` -> ``LEAGUE_API_URL``, the site's own URL, which the assistant's
  tools call for projections and trades. Required.

A value already set in the environment wins, so the function can also be configured directly.
"""

from __future__ import annotations

import logging
import os
from collections.abc import Callable, MutableMapping

log = logging.getLogger("dynasty_window.lambda")

# (environment variable to fill, variable holding the parameter name, required)
PARAMETERS: tuple[tuple[str, str, bool], ...] = (
    ("ANTHROPIC_API_KEY", "ANTHROPIC_API_KEY_PARAMETER", False),
    ("LEAGUE_API_URL", "LEAGUE_API_URL_PARAMETER", True),
)

# Returns the parameter's (decrypted) value, or None if it doesn't exist.
ParameterReader = Callable[[str], str | None]


class MissingParameterError(RuntimeError):
    pass


def load_parameters(env: MutableMapping[str, str], read: ParameterReader) -> list[str]:
    """Fills environment variables from SSM parameters. Returns the variables it set."""
    loaded = []
    for target, source, required in PARAMETERS:
        name = env.get(source, "").strip()
        if not name or env.get(target, "").strip():
            continue
        value = (read(name) or "").strip()
        if value:
            env[target] = value
            loaded.append(target)
        elif required:
            raise MissingParameterError(f"SSM parameter {name} (for {target}) is missing or empty")
        else:
            log.warning("SSM parameter %s is missing, so %s stays unset", name, target)
    return loaded


def ssm_reader() -> ParameterReader:
    """Reads SecureStrings with the function's IAM role. The client is made on first use."""
    client = None

    def read(name: str) -> str | None:
        nonlocal client
        if client is None:
            import boto3  # Provided by the Lambda runtime; not a dependency of the service itself.

            client = boto3.client("ssm")
        try:
            return client.get_parameter(Name=name, WithDecryption=True)["Parameter"]["Value"]
        except client.exceptions.ParameterNotFound:
            return None

    return read


def main() -> None:
    import uvicorn

    logging.basicConfig(level=logging.INFO)
    loaded = load_parameters(os.environ, ssm_reader())
    log.info("Loaded from SSM: %s", ", ".join(loaded) or "nothing")
    uvicorn.run(
        "app.main:app",
        host="127.0.0.1",
        port=int(os.environ.get("AWS_LWA_PORT", "8000")),
        # CloudFront puts the viewer's IP in X-Forwarded-For. Without this, every request would come
        # from the adapter on 127.0.0.1 and share one rate-limit bucket.
        proxy_headers=True,
        forwarded_allow_ips="*",
        log_level="info",
    )


if __name__ == "__main__":
    main()
