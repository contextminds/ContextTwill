FROM python:3.12-slim-bookworm AS python-deps

ENV PIP_NO_CACHE_DIR=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /build
COPY functions/document-to-pdf/requirements.txt .
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl \
    && curl -Lo /aws-lambda-rie https://github.com/aws/aws-lambda-runtime-interface-emulator/releases/latest/download/aws-lambda-rie \
    && chmod +x /aws-lambda-rie \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/* \
    && pip install --upgrade pip \
    && pip install --target /python -r requirements.txt


FROM python:3.12-slim-bookworm

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    DEBIAN_FRONTEND=noninteractive \
    HOME=/tmp \
    WORK_DIR=/tmp/bm-doc2pdf \
    SAL_USE_VCLPLUGIN=svp

# Install only the LibreOffice modules needed for Office-to-PDF conversion.
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        fontconfig \
        fonts-dejavu-core \
        fonts-liberation \
        fonts-noto-core \
        libreoffice-calc-nogui \
        libreoffice-core-nogui \
        libreoffice-impress-nogui \
        libreoffice-writer-nogui \
        qpdf \
    && apt-get clean \
    && rm -rf \
        /var/lib/apt/lists/* \
        /tmp/* \
        /var/tmp/* \
        /usr/share/doc/* \
        /usr/share/man/* \
        /usr/share/locale/*

WORKDIR /var/task
COPY --from=python-deps /python /usr/local/lib/python3.12/site-packages
COPY --from=python-deps /aws-lambda-rie /usr/local/bin/aws-lambda-rie
COPY functions/shared/shared ./shared
COPY functions/document-to-pdf/src ./src
COPY scripts/lambda-entrypoint.sh /lambda-entrypoint.sh
RUN chmod +x /lambda-entrypoint.sh

ENTRYPOINT ["/lambda-entrypoint.sh"]
CMD ["src.lambda_function.handler"]
