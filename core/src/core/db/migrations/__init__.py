"""Database schema version checks and transactional migrations."""

from core.db.migrations.v002_multi_user import (
    MigrationReport,
    SchemaVersionError,
    ensure_schema_v2,
    get_schema_version,
    migrate_v1_to_v2,
)

__all__ = [
    "MigrationReport",
    "SchemaVersionError",
    "ensure_schema_v2",
    "get_schema_version",
    "migrate_v1_to_v2",
]
