"""Runs the bundled downloader CLIs and returns supported media in JSON form."""

import contextlib
import ipaddress
import io
import json
import mimetypes
import re
import sys
from pathlib import Path
from urllib.parse import urlparse


INSTAGRAM_HOSTS = {"instagram.com"}
MEDIA_EXTENSIONS = {
    ".jpg",
    ".jpeg",
    ".png",
    ".gif",
    ".webp",
    ".heic",
    ".heif",
    ".avif",
    ".bmp",
    ".mp4",
    ".mov",
    ".webm",
    ".mkv",
    ".m4v",
    ".3gp",
    ".avi",
}
USERNAME_RE = re.compile(r"^[A-Za-z0-9._]{1,30}$")


def validate_source(source_url, tool):
    if not isinstance(source_url, str) or len(source_url) > 4096:
        raise ValueError("Paste one supported source URL.")
    parsed = urlparse(source_url.strip())
    if parsed.scheme not in {"http", "https"} or not parsed.hostname:
        raise ValueError("Only public HTTP(S) source URLs are supported.")
    if parsed.username is not None or parsed.password is not None:
        raise ValueError("Source URLs cannot include account credentials.")
    try:
        if parsed.port not in {None, 80, 443}:
            raise ValueError("Only standard HTTP(S) ports are supported.")
    except ValueError as error:
        raise ValueError("The source URL has an invalid port.") from error

    host = parsed.hostname.lower().rstrip(".")
    if tool not in {"instaloader", "gallery-dl", "yt-dlp"}:
        raise ValueError("Choose Instaloader, gallery-dl, or yt-dlp.")
    if host == "localhost" or host.endswith((".localhost", ".local", ".internal")):
        raise ValueError("Local network source URLs are not supported.")
    try:
        address = ipaddress.ip_address(host)
    except ValueError:
        address = None
    if address is not None and not address.is_global:
        raise ValueError("Private and local network source URLs are not supported.")

    if tool == "instaloader":
        if not any(host == domain or host.endswith("." + domain) for domain in INSTAGRAM_HOSTS):
            raise ValueError("Instaloader accepts public Instagram profile URLs.")
        segments = [part for part in parsed.path.split("/") if part]
        if len(segments) != 1 or not USERNAME_RE.fullmatch(segments[0]):
            raise ValueError("Instaloader accepts public Instagram profile URLs.")
    elif tool == "gallery-dl" and not _supports_gallery_dl(source_url):
        raise ValueError("gallery-dl does not recognize this source URL.")
    elif tool == "yt-dlp" and not _supports_yt_dlp(source_url):
        raise ValueError("yt-dlp does not recognize this source URL.")
    return parsed.geturl()


def _supports_gallery_dl(source_url):
    from gallery_dl import extractor

    return extractor.find(source_url) is not None


def _supports_yt_dlp(source_url):
    from yt_dlp.extractor import gen_extractor_classes

    return any(
        extractor.__name__ not in {"GenericIE", "UnsupportedURLIE"}
        and extractor.suitable(source_url)
        for extractor in gen_extractor_classes()
    )


def _run_cli(tool, source_url, output_dir, persistent_dir):
    previous_argv = sys.argv
    log = io.StringIO()
    try:
        if tool == "instaloader":
            from instaloader.__main__ import main

            username = next(part for part in urlparse(source_url).path.split("/") if part)
            sys.argv = [
                "instaloader",
                "--fast-update",
                "--dirname-pattern",
                str(output_dir),
                username,
            ]
            entrypoint = main
        elif tool == "gallery-dl":
            from gallery_dl import main

            sys.argv = [
                "gallery-dl",
                "--sleep",
                "2",
                "--download-archive",
                str(persistent_dir / "gallery-dl-archive.txt"),
                "--destination",
                str(output_dir),
                source_url,
            ]
            entrypoint = main
        elif tool == "yt-dlp":
            from yt_dlp import main

            entrypoint = lambda: main([
                "--no-playlist",
                "--write-info-json",
                "--write-description",
                "--format",
                "best[ext=mp4]/best",
                "--output",
                str(output_dir / "%(title).100B-%(id)s.%(ext)s"),
                source_url,
            ])
        else:
            raise ValueError("Choose Instaloader, gallery-dl, or yt-dlp.")

        with contextlib.redirect_stdout(log), contextlib.redirect_stderr(log):
            try:
                status = entrypoint()
            except SystemExit as error:
                status = error.code
            except Exception as error:
                message = f"{log.getvalue()}\n{error}"
                if re.search(r"\b429\b|too many requests|rate.?limit", message, re.IGNORECASE):
                    raise RuntimeError(
                        f"{tool} was rate-limited (HTTP 429). Wait before retrying."
                    ) from error
                raise RuntimeError(f"{tool} failed: {error}") from error
        if status not in (None, 0):
            message = log.getvalue()[-4000:]
            if re.search(r"\b429\b|too many requests|rate.?limit", message, re.IGNORECASE):
                raise RuntimeError(f"{tool} was rate-limited (HTTP 429). Wait before retrying.")
            raise RuntimeError(f"{tool} failed: {message.strip() or status}")
    finally:
        sys.argv = previous_argv


def _media_files(output_dir):
    for path in sorted(output_dir.rglob("*")):
        if path.is_file() and path.stat().st_size > 0 and path.suffix.lower() in MEDIA_EXTENSIONS:
            yield path


def download(source_url, tool, job_dir, persistent_dir):
    source_url = validate_source(source_url, tool)
    output_dir = Path(job_dir).resolve()
    data_dir = Path(persistent_dir).resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    data_dir.mkdir(parents=True, exist_ok=True)

    if tool == "instaloader":
        username = next(part for part in urlparse(source_url).path.split("/") if part)
        output_dir = data_dir / "instaloader" / username
        output_dir.mkdir(parents=True, exist_ok=True)
        existing_paths = {path.relative_to(output_dir).as_posix() for path in _media_files(output_dir)}
    else:
        existing_paths = set()

    _run_cli(tool, source_url, output_dir, data_dir)
    items = []
    for path in _media_files(output_dir):
        relative_path = path.relative_to(output_dir).as_posix()
        if tool == "instaloader" and relative_path in existing_paths:
            continue
        media_type = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
        if not media_type.startswith(("image/", "video/")):
            continue
        items.append({
            "path": str(path),
            "relative_path": relative_path,
            "name": path.name,
            "title": path.stem,
            "mime_type": media_type,
            "type": "video" if media_type.startswith("video/") else "image",
            "size_bytes": path.stat().st_size,
        })

    if not items:
        raise RuntimeError("No new supported media files were found; items may already be archived.")
    return json.dumps({"items": items}, separators=(",", ":"))
