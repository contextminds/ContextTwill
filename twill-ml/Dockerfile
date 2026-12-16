# Collect the extraction prompts of each bundled type. The folder customizations/ of the
# repository is a separate build context, see compose.yaml.
FROM python:3.12-slim AS type-prompts
COPY --from=customizations . /source
RUN mkdir /prompts && cd /source && \
    for type_dir in */; do \
      type_id="${type_dir%/}" && \
      cp -a "$type_id/prompts" "/prompts/$type_id" || exit 1; \
    done

FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    MALLOC_ARENA_MAX=2

WORKDIR /app

COPY requirements.txt ./

# Install CPU-only Torch before the remaining application requirements.
RUN pip install --no-cache-dir torch --index-url https://download.pytorch.org/whl/cpu && \
    pip install --no-cache-dir -r requirements.txt && \
    find /usr/local/lib/python3.12/site-packages -name tests -type d -exec rm -rf {} + && \
    find /usr/local/lib/python3.12/site-packages -name '*.pyc' -delete && \
    rm -rf /root/.cache/pip && \
    mkdir emb-model

COPY prompts ./default-prompts
COPY --from=type-prompts /prompts/ ./default-prompts/
COPY generated_grpc ./generated_grpc
COPY cm ./cm
COPY api.py ./
COPY --chmod=755 apply-customizations.sh /opt/twill/apply-customizations.sh

EXPOSE 9905

ENTRYPOINT ["/bin/bash", "-ec", "/opt/twill/apply-customizations.sh ml; exec \"$@\"", "--"]
CMD ["python", "api.py"]
