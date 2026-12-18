"""CLI unit tests for `watchctl body tape {add,list,delete}`."""

from __future__ import annotations

from pathlib import Path

import pytest

from cli.main import main
from core.db.connection import build_app_write_engine
from core.db.repository import WatchRepository


def test_cli_body_tape_add_list_delete(tmp_path: Path, capsys) -> None:
    db_path = tmp_path / "cli_tape.db"
    db_url = f"sqlite:///{db_path}"
    repo = WatchRepository(build_app_write_engine(db_url=db_url))
    repo.create_user(
        slug="alex",
        display_name="Alex",
        unit_system="imperial",
        tape_unit="in",
        is_default=True,
    )

    with pytest.raises(SystemExit) as exc_add:
        main(
            [
                "--db-url",
                db_url,
                "body",
                "tape",
                "add",
                "--date",
                "2026-12-01",
                "--part",
                "waist=32.0",
                "--part",
                "hip=38.0",
                "--notes",
                "Morning",
            ]
        )
    assert exc_add.value.code == 0
    out_add = capsys.readouterr().out
    assert "Logged tape session #1" in out_add

    with pytest.raises(SystemExit) as exc_list:
        main(["--db-url", db_url, "body", "tape", "list"])
    assert exc_list.value.code == 0
    out_list = capsys.readouterr().out
    assert "2026-12-01" in out_list
    assert "32.0in" in out_list

    with pytest.raises(SystemExit) as exc_del:
        main(["--db-url", db_url, "body", "tape", "delete", "1"])
    assert exc_del.value.code == 0
    out_del = capsys.readouterr().out
    assert "Deleted tape session #1" in out_del
