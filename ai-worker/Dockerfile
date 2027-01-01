FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY querymind_ai querymind_ai
USER nobody
CMD ["python", "-u", "-m", "querymind_ai.worker"]
