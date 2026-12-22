from __future__ import annotations

from typing import Any

import pytest
from botocore.exceptions import ClientError, EndpointConnectionError

from app.core.config import get_settings
from app.services import mailer


def _settings(**overrides: Any) -> Any:
    base = {
        "mail_from_address": "no-reply@repo.example.org",
        "mail_from_name": "Field Repository",
        "mail_reply_to": "help@repo.example.org",
        "mail_ses_region": "ap-south-1",
        "mail_ses_configuration_set": None,
        "next_public_app_url": "https://repo.example.org",
    }
    base.update(overrides)
    return get_settings().model_copy(update=base)


class _FakeSes:
    def __init__(self) -> None:
        self.error: Exception | None = None
        self.requests: list[dict[str, Any]] = []

    def send_email(self, **request: Any) -> dict[str, Any]:
        self.requests.append(request)
        if self.error is not None:
            raise self.error
        return {"MessageId": "ses-1"}


@pytest.fixture
def ses(monkeypatch: pytest.MonkeyPatch) -> dict[str, Any]:
    seen: dict[str, Any] = {"fake": _FakeSes()}

    def client(region: str, access_key: Any, secret_key: Any) -> _FakeSes:
        seen["region"] = region
        return seen["fake"]

    monkeypatch.setattr(mailer, "_ses_client", client)
    return seen


@pytest.mark.parametrize(
    ("error", "permanent"),
    [
        (ClientError({"Error": {"Code": "MessageRejected"}}, "SendEmail"), True),
        (ClientError({"Error": {"Code": "TooManyRequestsException"}}, "SendEmail"), False),
        (EndpointConnectionError(endpoint_url="https://email.ap-south-1.amazonaws.com"), False),
    ],
)
def test_a_refusal_is_classified_for_the_retry_rule(ses: dict[str, Any], error: Exception, permanent: bool) -> None:
    ses["fake"].error = error
    with pytest.raises(mailer.SendFailed) as raised:
        mailer.send(to="a@example.org", subject="s", text="t", html_body="h", settings=_settings())
    assert raised.value.permanent is permanent


def test_task_notices_name_the_task_escape_it_and_offer_the_opt_out() -> None:
    params = {
        "recipientName": "Asha",
        "taskTitle": "Photograph <the> looms",
        "actorName": "Ravi",
        "reason": "The <warp> shots are blurred",
    }
    sent_back = mailer.render(mailer.TASK_SENT_BACK, params, settings=_settings())
    assert sent_back.subject == "“Photograph <the> looms” has been sent back to you"
    assert "&lt;the&gt;" in sent_back.html and "<the>" not in sent_back.html
    assert "The <warp> shots are blurred" in sent_back.text
    assert "The &lt;warp&gt; shots are blurred" in sent_back.html
    assert "https://repo.example.org/tasks" in sent_back.text
    assert "turn these e-mails off in Settings" in sent_back.text
    assert "waiting for your approval" in mailer.render(mailer.TASK_SUBMITTED, params, settings=_settings()).text
    assert "approved your work" in mailer.render(mailer.TASK_APPROVED, params, settings=_settings()).text


@pytest.mark.parametrize(
    "address",
    [
        "admin@example.com",
        "user@site.example",
        "  admin@example.com.  ",
    ],
)
def test_reserved_addresses_are_recognised(address: str) -> None:
    assert mailer.is_reserved_email(address) is True
    assert mailer.reserved_email_domain(address) == address.strip().rsplit("@", 1)[1].rstrip(".").lower()
