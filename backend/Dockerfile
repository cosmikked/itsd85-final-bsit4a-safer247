FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

# Copy package metadata, Alembic config, source code, migrations, and GeoJSON data.
COPY pyproject.toml alembic.ini ./
COPY app ./app
COPY alembic ./alembic
COPY data ./data

RUN pip install --no-cache-dir .

# Run as a non-root user for container security.
RUN useradd --create-home --shell /bin/bash safer247 \
    && chown -R safer247:safer247 /app
USER safer247

EXPOSE 8000

# Single Uvicorn worker keeps the in-memory SSE broker and login rate limiter consistent.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
