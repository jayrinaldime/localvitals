"""Tests for `watchctl diet` CLI subcommands."""

from __future__ import annotations

from pathlib import Path

from cli.main import _cmd_diet, _cmd_profile, _make_repo, build_parser
from core.db.models import FoodItem


def test_watchctl_diet_cli_flow(tmp_path: Path, capsys: object) -> None:
    db_file = tmp_path / "cli_diet.db"
    parser = build_parser()

    assert _cmd_profile(parser.parse_args(["--db", str(db_file), "profile", "create", "Alex"])) == 0

    repo = _make_repo(parser.parse_args(["--db", str(db_file), "profile", "list"]))
    user = repo.resolve_user("alex")
    assert user is not None
    now = 1_765_000_000
    with repo.session() as sess, sess.begin():
        sess.add(
            FoodItem(
                user_id=user.user_id,
                client_uuid="fi-1",
                name="Greek Yogurt",
                serving_size_label="1 cup",
                kcal=160.0,
                protein_g=18.0,
                is_favorite=1,
                created_utc=now,
                updated_utc=now,
            )
        )

    assert (
        _cmd_diet(
            parser.parse_args(
                [
                    "--db",
                    str(db_file),
                    "--user",
                    "alex",
                    "diet",
                    "goals",
                    "--goal-type",
                    "fat_loss",
                    "--kcal",
                    "2000",
                    "--protein",
                    "155",
                ]
            )
        )
        == 0
    )

    assert (
        _cmd_diet(
            parser.parse_args(
                [
                    "--db",
                    str(db_file),
                    "--user",
                    "alex",
                    "diet",
                    "log",
                    "--meal",
                    "lunch",
                    "--name",
                    "Chicken Salad",
                    "--kcal",
                    "520",
                    "--protein",
                    "45",
                    "--date",
                    "2026-12-07",
                ]
            )
        )
        == 0
    )

    assert (
        _cmd_diet(
            parser.parse_args(
                [
                    "--db",
                    str(db_file),
                    "--user",
                    "alex",
                    "diet",
                    "summary",
                    "--days",
                    "7",
                    "--date",
                    "2026-12-07",
                ]
            )
        )
        == 0
    )

    assert (
        _cmd_diet(
            parser.parse_args(
                ["--db", str(db_file), "--user", "alex", "diet", "foods", "--favorites"]
            )
        )
        == 0
    )

    captured = capsys.readouterr().out  # type: ignore[attr-defined]
    assert "Updated goal" in captured
    assert "Chicken Salad" in captured
    assert "520 / 2000 kcal" in captured
    assert "Greek Yogurt" in captured
