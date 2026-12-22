from __future__ import annotations

from fastapi import HTTPException, status


class CapRefused(Exception):
    def __init__(self, detail: str, retry_after_seconds: int) -> None:
        super().__init__(detail)
        self.detail = detail
        self.retry_after_seconds = max(1, int(retry_after_seconds))


def refusal(code: str, message: str, status_code: int) -> HTTPException:
    return HTTPException(status_code=status_code, detail={"code": code, "message": message})


def not_found() -> HTTPException:
    return refusal("NOT_FOUND", "Not found", status.HTTP_404_NOT_FOUND)


def forbidden(message: str) -> HTTPException:
    return refusal("FORBIDDEN", message, status.HTTP_403_FORBIDDEN)


def invalid(message: str) -> HTTPException:
    return refusal("VALIDATION_FAILED", message, status.HTTP_422_UNPROCESSABLE_CONTENT)


def conflict(code: str, message: str) -> HTTPException:
    return refusal(code, message, status.HTTP_409_CONFLICT)
