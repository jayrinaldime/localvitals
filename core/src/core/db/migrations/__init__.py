"""Database schema version checks and transactional migrations."""

from core.db.migrations.v002_multi_user import (
    MigrationReport,
    SchemaVersionError,
    ensure_schema_v2,
    get_schema_version,
    migrate_v1_to_v2,
)
from core.db.migrations.v003_ble_scale import (
    ensure_v3_ble_scale_columns,
    migrate_v2_to_v3,
)

__all__ = [
    "MigrationReport",
    "SchemaVersionError",
    "ensure_schema_v2",
    "ensure_v3_ble_scale_columns",
    "get_schema_version",
    "migrate_v1_to_v2",
    "migrate_v2_to_v3",
]
