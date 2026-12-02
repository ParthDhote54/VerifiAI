FROM python:3.14-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app
RUN useradd --create-home --uid 10001 verifiai \
    && install -d -o verifiai -g verifiai /model-cache \
    && touch /model-cache/.initialized
COPY pyproject.toml .
COPY app app
COPY migrations migrations
COPY alembic.ini .
ARG AI_EXTRAS=""
RUN pip install --no-cache-dir ".${AI_EXTRAS}"
USER 10001:10001
EXPOSE 8000
CMD ["sh", "-c", "alembic upgrade head && exec uvicorn app.main:create_app --factory --host 0.0.0.0 --port 8000 --no-access-log"]
