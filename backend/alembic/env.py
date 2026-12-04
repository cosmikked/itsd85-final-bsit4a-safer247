"""Alembic migration environment configured for PostgreSQL 17 + PostGIS."""

from __future__ import annotations

from collections.abc import Callable
from logging.config import fileConfig

from alembic import context
from geoalchemy2 import alembic_helpers
from sqlalchemy import Connection, engine_from_config, pool, text

import app.db.models  # noqa: F401 — registers all 11 ORM models onto Base.metadata
from app.core import get_settings
from app.db import Base

config = context.config

if config.config_file_name is not None:
    fileConfig(config.config_file_name)

# Escape `%` because configparser treats `%` as interpolation syntax.
database_url = get_settings().require_database_url().replace("%", "%%")
config.set_main_option("sqlalchemy.url", database_url)

target_metadata = Base.metadata

_IGNORED_POSTGIS_SCHEMAS = {"topology", "tiger", "tiger_data"}

_EXTENSION_TABLES_SQL = text(
    """
    SELECT c.relname
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    LEFT JOIN pg_depend d
      ON d.objid = c.oid
     AND d.classid = 'pg_class'::regclass
     AND d.deptype = 'e'
    WHERE c.relkind IN ('r', 'p')
      AND (n.nspname <> 'public' OR d.objid IS NOT NULL)
    """
)


def _get_extension_and_non_public_tables(connection: Connection) -> set[str]:
    """Return extension-owned or non-public tables exposed on search_path."""
    rows = connection.execute(_EXTENSION_TABLES_SQL)
    return {str(row[0]) for row in rows}


def _make_include_object(
    ignored_tables: set[str],
) -> Callable[[object, str | None, str, bool, object], bool]:
    """Build an Alembic include_object filter that skips PostGIS extension tables."""

    def include_object_with_postgis(
        obj: object,
        name: str | None,
        obj_type: str,
        reflected: bool,
        compare_to: object,
    ) -> bool:
        if getattr(obj, "schema", None) in _IGNORED_POSTGIS_SCHEMAS:
            return False
        if obj_type == "table" and name in ignored_tables:
            return False
        if obj_type == "index":
            table_name = getattr(getattr(obj, "table", None), "name", None)
            if table_name in ignored_tables:
                return False
        return bool(alembic_helpers.include_object(obj, name, obj_type, reflected, compare_to))

    return include_object_with_postgis


def run_migrations_offline() -> None:
    """Run migrations in 'offline' mode without a live DB connection."""
    url = config.get_main_option("sqlalchemy.url")
    context.configure(
        url=url,
        target_metadata=target_metadata,
        literal_binds=True,
        dialect_opts={"paramstyle": "named"},
        compare_type=True,
        include_object=_make_include_object(set()),
        process_revision_directives=alembic_helpers.writer,
        render_item=alembic_helpers.render_item,
    )

    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    """Run migrations in 'online' mode with a live PostgreSQL/PostGIS connection."""
    connectable = engine_from_config(
        config.get_section(config.config_ini_section, {}),
        prefix="sqlalchemy.",
        poolclass=pool.NullPool,
    )

    with connectable.connect() as connection:
        ignored_tables = _get_extension_and_non_public_tables(connection)
        # End SQLAlchemy 2.0's autobegin read transaction so Alembic owns migration commits.
        connection.rollback()
        context.configure(
            connection=connection,
            target_metadata=target_metadata,
            compare_type=True,
            include_object=_make_include_object(ignored_tables),
            process_revision_directives=alembic_helpers.writer,
            render_item=alembic_helpers.render_item,
        )

        with context.begin_transaction():
            context.run_migrations()


if context.is_offline_mode():
    run_migrations_offline()
else:
    run_migrations_online()
