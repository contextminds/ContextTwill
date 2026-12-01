FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /opt/twill-test
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt
COPY twill_test ./twill_test
COPY contracts ./contracts
COPY fixtures ./fixtures
COPY tests ./tests
COPY pytest.ini README.md ./
ENTRYPOINT ["python", "-m", "twill_test"]
