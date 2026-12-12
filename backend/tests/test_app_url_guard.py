from __future__ import annotations


import pytest

from app.core import config


def _settings(app_env: str, url: str) -> config.Settings:
    return config.Settings(APP_ENV=app_env, NEXT_PUBLIC_APP_URL=url)


@pytest.mark.parametrize(
    "url",
    [
        "http://localhost:3000",
        "https://localhost:3000",
        "http://portal.example.org",
        "https://127.0.0.1",
        "https://10.0.0.4",
        "https://0.0.0.0:3000",
        "https://web.localhost",
        "",
    ],
)
def test_production_refuses_to_boot_on_a_local_or_plain_http_app_url(url: str) -> None:
    with pytest.raises(RuntimeError, match="NEXT_PUBLIC_APP_URL"):
        config.verify_app_url_configuration(_settings("production", url))
