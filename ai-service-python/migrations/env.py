from alembic import context
from sqlalchemy import create_engine

from app.config import Settings


url = Settings.from_env().database_url.get_secret_value()
if context.is_offline_mode():
    context.configure(url=url, version_table_schema="intelligence", literal_binds=True)
    with context.begin_transaction():
        context.run_migrations()
else:
    engine = create_engine(url, pool_pre_ping=True, hide_parameters=True, connect_args={"connect_timeout": 4})
    with engine.connect() as connection:
        context.configure(connection=connection, version_table_schema="intelligence", transactional_ddl=True)
        with context.begin_transaction():
            context.run_migrations()
