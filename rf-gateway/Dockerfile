FROM python:3.12-slim 

# Install Linux Direwolf 
RUN apt-get update \
    && apt-get install -y --no-install-recommends direwolf \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

# Install Python dependencies first so Docker caches this layer across code edits
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Copy rf-gateway source files into /app/
COPY afsk.py direwolf.py frames.py gateway.py kiss_client.py routes.py server.py ./

# Run as a non-root user for container security
# rfgateway (username) owns every file in /app as well as group rfgateway
RUN useradd --create-home --shell /bin/bash rfgateway \
    && chown -R rfgateway:rfgateway /app
USER rfgateway

EXPOSE 8100

# Executes `uvicorn server:app --host 0.0.0.0 --port 8100` 
CMD ["uvicorn", "server:app", "--host", "0.0.0.0", "--port", "8100"]
