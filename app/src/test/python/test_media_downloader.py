import json
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch

from media_downloader import _run_cli, download, validate_source


class SourceValidationTests(unittest.TestCase):
    def test_instaloader_accepts_profile_not_post_urls(self):
        self.assertEqual(
            validate_source("https://www.instagram.com/example/", "instaloader"),
            "https://www.instagram.com/example/",
        )
        with self.assertRaises(ValueError):
            validate_source("https://instagram.com/p/shortcode/", "instaloader")

    def test_local_network_and_wrong_tool_sources_are_rejected(self):
        with self.assertRaises(ValueError):
            validate_source("http://127.0.0.1/admin", "yt-dlp")
        with self.assertRaises(ValueError):
            validate_source("https://youtube.com/watch?v=abc", "instaloader")

    def test_embedded_credentials_are_rejected(self):
        with self.assertRaises(ValueError):
            validate_source("https://user:password@youtube.com/watch?v=abc", "yt-dlp")

    def test_instaloader_manifest_includes_only_new_media(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            job_dir = root / "jobs" / "current"
            persistent_dir = root / "persistent"
            profile_dir = persistent_dir / "instaloader" / "example"
            profile_dir.mkdir(parents=True)
            (profile_dir / "old.jpg").write_bytes(b"old")

            def create_new_media(_tool, _url, output_dir, _persistent):
                (output_dir / "new.jpg").write_bytes(b"new")
                (output_dir / "caption.txt").write_text("caption")

            with patch("media_downloader._run_cli", side_effect=create_new_media):
                result = json.loads(download(
                    "https://instagram.com/example/",
                    "instaloader",
                    str(job_dir),
                    str(persistent_dir),
                ))

            self.assertEqual(["new.jpg"], [item["name"] for item in result["items"]])
            self.assertEqual("image/jpeg", result["items"][0]["mime_type"])

    def test_video_downloader_omits_metadata_sidecars_from_media_list(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            job_dir = root / "jobs" / "current"
            persistent_dir = root / "persistent"

            def create_media(_tool, _url, output_dir, _persistent):
                (output_dir / "clip.mp4").write_bytes(b"video")
                (output_dir / "clip.info.json").write_text("{}")

            with patch("media_downloader._supports_yt_dlp", return_value=True), \
                    patch("media_downloader._run_cli", side_effect=create_media):
                result = json.loads(download(
                    "https://youtube.com/watch?v=abc",
                    "yt-dlp",
                    str(job_dir),
                    str(persistent_dir),
                ))

            self.assertEqual(["clip.mp4"], [item["name"] for item in result["items"]])
            self.assertEqual("video/mp4", result["items"][0]["mime_type"])


class DownloaderOptionTests(unittest.TestCase):
    def test_instaloader_uses_incremental_profile_mode(self):
        captured = []
        package = types.ModuleType("instaloader")
        package.__path__ = []
        entrypoint = types.ModuleType("instaloader.__main__")
        entrypoint.main = lambda: captured.extend(sys.argv)
        original_argv = sys.argv[:]

        with patch.dict(sys.modules, {
            "instaloader": package,
            "instaloader.__main__": entrypoint,
        }):
            _run_cli(
                "instaloader",
                "https://instagram.com/example/",
                Path("/tmp/profile"),
                Path("/tmp/persistent"),
            )

        self.assertIn("--fast-update", captured)
        self.assertIn("--dirname-pattern", captured)
        self.assertEqual(original_argv, sys.argv)

    def test_gallery_dl_uses_throttling_and_download_archive(self):
        captured = []
        gallery_dl = types.ModuleType("gallery_dl")
        gallery_dl.main = lambda: captured.extend(sys.argv)

        with patch.dict(sys.modules, {"gallery_dl": gallery_dl}):
            _run_cli(
                "gallery-dl",
                "https://imgur.com/a/example",
                Path("/tmp/gallery"),
                Path("/tmp/persistent"),
            )

        self.assertEqual("2", captured[captured.index("--sleep") + 1])
        self.assertIn("--download-archive", captured)
        self.assertIn("--destination", captured)

    def test_yt_dlp_saves_single_video_metadata(self):
        captured = []
        yt_dlp = types.ModuleType("yt_dlp")
        yt_dlp.main = lambda argv=None: captured.extend(argv or [])

        with patch.dict(sys.modules, {"yt_dlp": yt_dlp}):
            _run_cli(
                "yt-dlp",
                "https://youtube.com/watch?v=abc",
                Path("/tmp/video"),
                Path("/tmp/persistent"),
            )

        self.assertIn("--no-playlist", captured)
        self.assertIn("--write-info-json", captured)
        self.assertIn("--write-description", captured)


if __name__ == "__main__":
    unittest.main()
