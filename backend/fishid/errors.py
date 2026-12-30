"""Failures the app should tell the user about, with a message that is safe to show."""


class AnalyzeError(Exception):
    """[detail] goes to the client as-is (Traditional Chinese). Never put exception text from
    the Anthropic SDK or file paths in it; those belong in the server log."""

    def __init__(self, status: int, detail: str):
        super().__init__(detail)
        self.status = status
        self.detail = detail
