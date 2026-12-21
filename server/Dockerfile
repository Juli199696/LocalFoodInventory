FROM python:3.12-slim

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

ENV LFI_DATA=/data \
    PORT=8095 \
    STRATA_URL=http://host.docker.internal:47831/v1

VOLUME ["/data"]
EXPOSE 8095

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8095"]
