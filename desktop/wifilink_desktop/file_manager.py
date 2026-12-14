from __future__ import annotations

import base64
import mimetypes
import os
import shutil
import threading
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, Iterator, List, Optional, Tuple


@dataclass
class ActiveUpload:
    transfer_id: str
    dest_path: Path
    temp_path: Path
    file_handle: object
    total_bytes: int
    written_bytes: int = 0


def parse_xdg_user_dirs(home: Path) -> Dict[str, Path]:
    defaults = {
        "home": home,
        "desktop": home / "Desktop",
        "documents": home / "Documents",
        "downloads": home / "Downloads",
        "pictures": home / "Pictures",
        "videos": home / "Videos",
        "music": home / "Music",
        "applications": home / ".local" / "share" / "applications",
    }
    cfg = home / ".config" / "user-dirs.dirs"
    if not cfg.exists():
        return defaults

    mapping = {
        "XDG_DESKTOP_DIR": "desktop",
        "XDG_DOCUMENTS_DIR": "documents",
        "XDG_DOWNLOAD_DIR": "downloads",
        "XDG_PICTURES_DIR": "pictures",
        "XDG_VIDEOS_DIR": "videos",
        "XDG_MUSIC_DIR": "music",
    }
    for line in cfg.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        key = mapping.get(k.strip())
        if not key:
            continue
        val = v.strip().strip('"').replace("$HOME", str(home))
        p = Path(val).expanduser()
        if p.exists():
            defaults[key] = p
    return defaults


class LinuxFileManager:
    """Permission-respecting Linux file manager confined under root_dir (default $HOME)."""

    def __init__(self, root_dir: Optional[Path] = None) -> None:
        self.root_dir = (root_dir or Path.home()).resolve()
        self._lock = threading.Lock()
        self._uploads: Dict[str, ActiveUpload] = {}
        self._cancelled_transfers: set[str] = set()

    def bookmarks(self) -> List[dict]:
        dirs = parse_xdg_user_dirs(self.root_dir)
        user_apps = self.root_dir / "Applications"
        if not dirs.get("applications", Path()).exists() and user_apps.exists():
            dirs["applications"] = user_apps
        elif user_apps.exists():
            dirs["apks"] = user_apps
        out: List[dict] = []
        labels = [
            ("home", "Home"),
            ("desktop", "Desktop"),
            ("downloads", "Downloads"),
            ("documents", "Documents"),
            ("pictures", "Pictures"),
            ("videos", "Videos"),
            ("music", "Music"),
            ("applications", "Applications"),
            ("apks", "Applications & APKs"),
        ]
        for bid, label in labels:
            target = dirs.get(bid)
            if not target:
                continue
            try:
                rel = "" if target.resolve() == self.root_dir else str(target.resolve().relative_to(self.root_dir))
            except Exception:
                continue
            if bid == "home" or target.exists():
                out.append({"id": bid, "label": label, "relativePath": rel.replace("\\", "/")})
        return out

    def resolve_confined(self, rel_path: str) -> Path:
        clean = rel_path.replace("\\", "/").lstrip("/")
        candidate = (self.root_dir / clean).resolve() if clean else self.root_dir
        if candidate != self.root_dir and self.root_dir not in candidate.parents:
            raise PermissionError(f"Path outside allowed Linux directory: {rel_path}")
        return candidate

    def _entry_dict(self, path: Path) -> dict:
        st = path.stat()
        rel = "" if path.resolve() == self.root_dir else str(path.resolve().relative_to(self.root_dir)).replace("\\", "/")
        mime = None if path.is_dir() else (mimetypes.guess_type(path.name)[0] or "application/octet-stream")
        return {
            "name": path.name,
            "relativePath": rel,
            "isDirectory": path.is_dir(),
            "sizeBytes": 0 if path.is_dir() else st.st_size,
            "lastModifiedMs": int(st.st_mtime * 1000),
            "mimeType": mime,
        }

    def list_dir(self, rel_path: str = "") -> dict:
        try:
            target = self.resolve_confined(rel_path)
            if not target.exists() or not target.is_dir():
                return self._error_list(rel_path, "Directory not found")
            entries: List[dict] = []
            for child in target.iterdir():
                if child.name.startswith("."):
                    continue
                try:
                    entries.append(self._entry_dict(child))
                except PermissionError:
                    continue
            entries.sort(key=lambda e: (not e["isDirectory"], e["name"].lower()))
            disk = shutil.disk_usage(str(target))
            rel_norm = "" if target == self.root_dir else str(target.relative_to(self.root_dir)).replace("\\", "/")
            return {
                "type": "file_list_response",
                "relativePath": rel_norm,
                "rootLabel": f"Linux · {self.root_dir.name}",
                "entries": entries,
                "totalBytes": disk.total,
                "freeBytes": disk.free,
                "isInternalStorage": True,
                "bookmarks": self.bookmarks(),
                "error": None,
            }
        except PermissionError as exc:
            return self._error_list(rel_path, str(exc))
        except Exception as exc:
            return self._error_list(rel_path, f"Unable to read directory: {exc}")

    def search(self, query: str, rel_path: str = "", max_results: int = 120) -> dict:
        q = query.strip().lower()
        if not q:
            return self.list_dir(rel_path)
        try:
            base = self.resolve_confined(rel_path)
            matches: List[dict] = []
            for root, dirnames, filenames in os.walk(base):
                dirnames[:] = [d for d in dirnames if not d.startswith(".")]
                for name in dirnames + filenames:
                    if name.startswith("."):
                        continue
                    if q in name.lower():
                        p = Path(root) / name
                        try:
                            matches.append(self._entry_dict(p))
                        except Exception:
                            continue
                        if len(matches) >= max_results:
                            break
                if len(matches) >= max_results:
                    break
            matches.sort(key=lambda e: (not e["isDirectory"], e["name"].lower()))
            disk = shutil.disk_usage(str(base))
            return {
                "type": "file_list_response",
                "relativePath": rel_path,
                "rootLabel": f"Search · {query}",
                "entries": matches,
                "totalBytes": disk.total,
                "freeBytes": disk.free,
                "isInternalStorage": True,
                "bookmarks": self.bookmarks(),
                "error": None,
            }
        except Exception as exc:
            return self._error_list(rel_path, str(exc))

    def perform_action(self, msg: dict) -> Tuple[dict, Optional[dict]]:
        action = msg.get("action")
        rel = msg.get("relativePath", "")
        arg = msg.get("argument")
        dest_rel = msg.get("destinationPath")
        try:
            if action == "PREVIEW_TEXT":
                target = self.resolve_confined(rel)
                if not target.is_file():
                    return self.list_dir(str(Path(rel).parent) if rel else ""), {
                        "type": "file_preview_response",
                        "relativePath": rel,
                        "fileName": target.name,
                        "error": "Not a readable file",
                    }
                mime = mimetypes.guess_type(target.name)[0] or "application/octet-stream"
                size = target.stat().st_size
                if mime.startswith("image/") and size <= 2 * 1024 * 1024:
                    img_b64 = base64.b64encode(target.read_bytes()).decode("ascii")
                    return self.list_dir(self._parent_rel(rel)), {
                        "type": "file_preview_response",
                        "relativePath": rel,
                        "fileName": target.name,
                        "imageBase64": img_b64,
                        "mimeType": mime,
                        "sizeBytes": size,
                    }
                raw_text = target.read_bytes()[:65536].decode("utf-8", errors="replace")
                return self.list_dir(self._parent_rel(rel)), {
                    "type": "file_preview_response",
                    "relativePath": rel,
                    "fileName": target.name,
                    "textPreview": raw_text,
                    "mimeType": mime,
                    "sizeBytes": size,
                }

            if action == "CREATE_FOLDER":
                parent = self.resolve_confined(rel)
                if not arg:
                    return self._error_list(rel, "Folder name required"), None
                safe_name = Path(arg.strip()).name
                (parent / safe_name).mkdir(parents=False, exist_ok=True)
                return self.list_dir(rel), None

            if action == "RENAME":
                src = self.resolve_confined(rel)
                if not arg:
                    return self._error_list(self._parent_rel(rel), "New name required"), None
                safe_name = Path(arg.strip()).name
                dst = self.resolve_confined(
                    str((Path(rel).parent / safe_name) if "/" in rel else Path(safe_name))
                )
                src.rename(dst)
                return self.list_dir(self._parent_rel(rel)), None

            if action in ("COPY", "MOVE"):
                src = self.resolve_confined(rel)
                dest_dir = self.resolve_confined(dest_rel or "")
                dst = dest_dir / src.name
                if action == "COPY":
                    if src.is_dir():
                        shutil.copytree(src, dst, dirs_exist_ok=True)
                    else:
                        shutil.copy2(src, dst)
                else:
                    shutil.move(str(src), str(dst))
                return self.list_dir(self._parent_rel(rel)), None

            if action == "DELETE":
                target = self.resolve_confined(rel)
                if target == self.root_dir:
                    return self._error_list("", "Refusing to delete home root"), None
                if target.is_dir():
                    shutil.rmtree(target)
                else:
                    target.unlink()
                return self.list_dir(self._parent_rel(rel)), None

            return self._error_list(rel, f"Unsupported action {action}"), None
        except Exception as exc:
            return self._error_list(self._parent_rel(rel), str(exc)), None

    def begin_upload(self, transfer_id: str, file_name: str, dest_dir_rel: str, total_bytes: int) -> None:
        dest_dir = self.resolve_confined(dest_dir_rel)
        dest_dir.mkdir(parents=True, exist_ok=True)
        safe_name = Path(file_name).name or f"upload_{uuid.uuid4().hex[:6]}"
        dest_path = dest_dir / safe_name
        temp_path = dest_dir / f".wifilink_part_{transfer_id}"
        fh = open(temp_path, "wb")
        with self._lock:
            self._uploads[transfer_id] = ActiveUpload(
                transfer_id=transfer_id,
                dest_path=dest_path,
                temp_path=temp_path,
                file_handle=fh,
                total_bytes=total_bytes,
            )

    def write_upload_chunk(self, transfer_id: str, data_b64: str) -> None:
        with self._lock:
            if transfer_id in self._cancelled_transfers:
                return
            up = self._uploads.get(transfer_id)
        if not up:
            return
        chunk = base64.b64decode(data_b64)
        up.file_handle.write(chunk)  # type: ignore[attr-defined]
        up.written_bytes += len(chunk)

    def finish_upload(self, transfer_id: str, success: bool) -> Optional[Path]:
        with self._lock:
            up = self._uploads.pop(transfer_id, None)
            cancelled = transfer_id in self._cancelled_transfers
        if not up:
            return None
        try:
            up.file_handle.close()  # type: ignore[attr-defined]
        except Exception:
            pass
        if success and not cancelled:
            up.temp_path.replace(up.dest_path)
            return up.dest_path
        try:
            if up.temp_path.exists():
                up.temp_path.unlink()
        except Exception:
            pass
        return None

    def cancel_transfer(self, transfer_id: str) -> None:
        with self._lock:
            self._cancelled_transfers.add(transfer_id)
        self.finish_upload(transfer_id, success=False)

    def is_cancelled(self, transfer_id: str) -> bool:
        with self._lock:
            return transfer_id in self._cancelled_transfers

    def iter_download_packets(self, rel_path: str, chunk_bytes: int = 48 * 1024) -> Iterator[dict]:
        target = self.resolve_confined(rel_path)
        transfer_id = str(uuid.uuid4())
        if not target.is_file():
            yield {"type": "file_transfer_complete", "transferId": transfer_id, "success": False, "error": "File not found"}
            return
        total = target.stat().st_size
        mime = mimetypes.guess_type(target.name)[0] or "application/octet-stream"
        yield {
            "type": "file_transfer_start",
            "transferId": transfer_id,
            "fileName": target.name,
            "destinationDirPath": "",
            "totalBytes": total,
            "mimeType": mime,
        }
        idx = 0
        try:
            with open(target, "rb") as fh:
                while True:
                    if self.is_cancelled(transfer_id):
                        yield {"type": "file_transfer_complete", "transferId": transfer_id, "success": False, "error": "Transfer cancelled"}
                        return
                    buf = fh.read(chunk_bytes)
                    if not buf:
                        break
                    yield {
                        "type": "file_transfer_chunk",
                        "transferId": transfer_id,
                        "chunkIndex": idx,
                        "dataBase64": base64.b64encode(buf).decode("ascii"),
                    }
                    idx += 1
            yield {"type": "file_transfer_complete", "transferId": transfer_id, "success": True, "error": None}
        except Exception as exc:
            yield {"type": "file_transfer_complete", "transferId": transfer_id, "success": False, "error": str(exc)}

    def _parent_rel(self, rel_path: str) -> str:
        p = Path(rel_path).parent
        return "" if str(p) == "." else str(p).replace("\\", "/")

    def _error_list(self, rel_path: str, message: str) -> dict:
        return {
            "type": "file_list_response",
            "relativePath": rel_path,
            "rootLabel": f"Linux · {self.root_dir.name}",
            "entries": [],
            "totalBytes": 0,
            "freeBytes": 0,
            "isInternalStorage": True,
            "bookmarks": self.bookmarks(),
            "error": message,
        }
