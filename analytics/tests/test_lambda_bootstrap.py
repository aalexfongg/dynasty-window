import pytest

from app.lambda_bootstrap import MissingParameterError, load_parameters

STORE = {
    "/dw/anthropic-api-key": "sk-ant-test",
    "/dw/site-url": "https://d123.cloudfront.net",
}


def read(name: str) -> str | None:
    return STORE.get(name)


def test_fills_variables_from_parameters():
    env = {
        "ANTHROPIC_API_KEY_PARAMETER": "/dw/anthropic-api-key",
        "LEAGUE_API_URL_PARAMETER": "/dw/site-url",
    }

    assert load_parameters(env, read) == ["ANTHROPIC_API_KEY", "LEAGUE_API_URL"]
    assert env["ANTHROPIC_API_KEY"] == "sk-ant-test"
    assert env["LEAGUE_API_URL"] == "https://d123.cloudfront.net"


def test_missing_key_leaves_the_assistant_off():
    env = {
        "ANTHROPIC_API_KEY_PARAMETER": "/dw/not-created",
        "LEAGUE_API_URL_PARAMETER": "/dw/site-url",
    }

    assert load_parameters(env, read) == ["LEAGUE_API_URL"]
    assert "ANTHROPIC_API_KEY" not in env


def test_missing_league_url_fails_startup():
    env = {"LEAGUE_API_URL_PARAMETER": "/dw/not-created"}

    with pytest.raises(MissingParameterError):
        load_parameters(env, read)


def test_values_already_in_the_environment_win():
    env = {
        "ANTHROPIC_API_KEY": "sk-ant-direct",
        "ANTHROPIC_API_KEY_PARAMETER": "/dw/anthropic-api-key",
    }
    reads = []

    assert load_parameters(env, lambda name: reads.append(name) or None) == []
    assert env["ANTHROPIC_API_KEY"] == "sk-ant-direct"
    assert reads == []


def test_nothing_configured_reads_nothing():
    assert load_parameters({}, lambda name: pytest.fail("should not read")) == []
