"""Собирает автономную версию HTML-прототипа с изображениями и их источниками."""

from base64 import b64encode
from functools import lru_cache
from html import escape
from pathlib import Path
import re


MOCKUPS = Path(__file__).resolve().parents[1]
IMAGE_PATH = re.compile(r"\bimages/[\w.-]+\.(?:jpg|jpeg|png|svg)\b")
MEDIA_TYPES = {
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".png": "image/png",
    ".svg": "image/svg+xml",
}


@lru_cache(maxsize=None)
def image_data_uri(relative_path: str) -> str:
    path = MOCKUPS / relative_path
    data = b64encode(path.read_bytes()).decode("ascii")
    return f"data:{MEDIA_TYPES[path.suffix]};base64,{data}"


def main() -> None:
    source = (MOCKUPS / "prototype.html").read_text(encoding="utf-8")
    page = IMAGE_PATH.sub(lambda match: image_data_uri(match[0]), source)
    sources = (MOCKUPS / "images" / "SOURCES.md").read_text(encoding="utf-8")
    credits = f'<template id="embedded-image-sources"><pre>{escape(sources)}</pre></template>'
    content, closing_tag, tail = page.rpartition("</body>")
    if not closing_tag:
        raise ValueError("В prototype.html отсутствует закрывающий тег body")
    output = MOCKUPS / "prototype-standalone.html"
    output.write_text(f"{content}{credits}\n{closing_tag}{tail}", encoding="utf-8")


if __name__ == "__main__":
    main()
