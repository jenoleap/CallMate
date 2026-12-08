FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && useradd --uid 10001 --create-home callmate && mkdir /data && chown callmate /data
COPY account-deletion.html account-deletion.js accounts.py onboarding.py main.py storage.py voices.py audio_codecs.py readiness.py local_setup.py call_history.py assistant_settings.py call_pacing.py live_monitor.py listen_translation.py expo_claim.py expo_launch.py ./
USER callmate
COPY cloud_state.py scheduled_calls.py ./
ENV DATABASE_PATH=/data/callmate-gemini.sqlite3
EXPOSE 8080
CMD ["python", "-m", "uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8080", "--no-access-log", "--ws-max-size", "65536"]
