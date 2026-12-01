#!/usr/bin/env bash
set -Eeuo pipefail
umask 077

# Do not print configuration values: JVM properties can contain credentials.
fail() {
  printf 'Error: %s\n' "$1" >&2
  exit 1
}

# Bound arithmetic and reject suffixes, signs and leading-zero octal inputs.
require_memory_mb() {
  [[ "$2" =~ ^[1-9][0-9]{0,8}$ ]] || fail "$1 must be a positive integer in MiB."
}

# Publish a complete private file without replacing another startup's salts.
create_hash_salts() (
  local salt_file=$1 temporary_file key value
  temporary_file=$(mktemp -- "${salt_file}.XXXXXX") || fail 'Cannot create a temporary hash-salt file.'
  trap 'rm -f -- "$temporary_file"' EXIT

  for key in HASH_PROVIDER_UNI HASH_PROVIDER_GRAPH HASH_PROVIDER_KB; do
    IFS= read -r -N 32 value < <(LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom) || \
      fail 'Cannot generate a hash salt.'
    printf '%s=%s\n' "$key" "$value" || fail 'Cannot write the hash-salt file.'
  done > "$temporary_file"

  if ! ln -T -- "$temporary_file" "$salt_file" 2>/dev/null; then
    [[ -e "$salt_file" || -L "$salt_file" ]] || fail 'Cannot publish /root/storage/.hash-salts.'
  fi
)

# Read literal assignments, validating the entire file before exporting any value.
load_hash_salts() {
  local salt_file=/root/storage/.hash-salts LC_ALL=C line key
  local -A salts=()
  if [[ ! -e "$salt_file" && ! -L "$salt_file" ]]; then
    create_hash_salts "$salt_file"
  fi
  [[ -f "$salt_file" && ! -L "$salt_file" && -r "$salt_file" ]] || \
    fail '/root/storage/.hash-salts must be a readable regular file.'

  while IFS= read -r line || [[ -n "$line" ]]; do
    [[ "${line%$'\r'}" =~ ^(HASH_PROVIDER_UNI|HASH_PROVIDER_GRAPH|HASH_PROVIDER_KB)=([A-Za-z0-9]{32})$ ]] || \
      fail 'Invalid entry in /root/storage/.hash-salts.'
    key=${BASH_REMATCH[1]}
    [[ ! ${salts[$key]+present} ]] || fail 'Duplicate key in /root/storage/.hash-salts.'
    salts[$key]=${BASH_REMATCH[2]}
  done < "$salt_file"

  for key in HASH_PROVIDER_UNI HASH_PROVIDER_GRAPH HASH_PROVIDER_KB; do
    [[ ${salts[$key]+present} ]] || fail "Missing $key in /root/storage/.hash-salts."
  done
  export HASH_PROVIDER_UNI="${salts[HASH_PROVIDER_UNI]}" \
    HASH_PROVIDER_GRAPH="${salts[HASH_PROVIDER_GRAPH]}" \
    HASH_PROVIDER_KB="${salts[HASH_PROVIDER_KB]}"
}

heap_mb="${BACKEND_HEAP_MB:-768}"
memory_mb="${BACKEND_MEMORY_LIMIT_MB:-1024}"
require_memory_mb BACKEND_HEAP_MB "$heap_mb"
require_memory_mb BACKEND_MEMORY_LIMIT_MB "$memory_mb"
(( heap_mb < memory_mb )) || fail 'Backend heap must leave room below the container memory limit.'
level="${LOG_LEVEL:-INFO}"
[[ "$level" =~ ^(TRACE|DEBUG|INFO|WARN|ERROR|OFF)$ ]] || fail 'Invalid LOG_LEVEL.'

# Community configuration fixes conversion ownership; the application validates it.
[[ -n "${DOC2PDF_DOCKER_NETWORK:-}" ]] || fail 'Missing DOC2PDF_DOCKER_NETWORK.'

# Validate mounted asset types before starting Java; never initialize host assets.
for asset in /root/hostnames /root/subscriptions.json \
  /root/elastic-search-setting-data-common.json /root/elastic-search-setting-embeddings.json \
  /root/elastic-search-setting-user.json; do
  [[ -f "$asset" && -r "$asset" && -s "$asset" ]] || fail 'A required backend asset is missing, empty or not a readable file.'
done
awk 'NF { found=1 } END { exit !found }' /root/hostnames || fail 'The hostnames file must contain a hostname.'
[[ -d /root/email-templates && -r /root/email-templates && -x /root/email-templates ]] || fail 'Email templates must be a readable directory.'
[[ -d /root/storage && -w /root/storage ]] || fail 'Backend storage must be a writable directory.'

# Initialize directories after the storage bind is mounted, preserving existing data.
# Reindex paths are marker files, so only their parent directory is created.
for directory in /root/storage/db /root/storage/cache \
  /root/storage/temp /root/storage/temp/compressed-files /root/storage/s3-emulator; do
  mkdir -p -- "$directory" || fail "Cannot create backend storage directory: $directory"
  [[ -d "$directory" && -w "$directory" && -x "$directory" ]] || \
    fail "Backend storage directory must be writable and searchable: $directory"
done

load_hash_salts

# Java's argument-file syntax preserves quoted operator options without shell eval.
mkdir -p /run/twill-api
args_file=/run/twill-api/jvm.args
{
  printf '%s\n' "-Xmx${heap_mb}m" \
    '-Dconfig.file=/opt/twill/community.conf' \
    '-Duser.country=US' '-Duser.language=en' '-Djava.awt.headless=true' \
    '-Djava.net.preferIPv4Stack=true' '-Dfile.encoding=UTF-8' \
    "-Dorg.slf4j.simpleLogger.defaultLogLevel=$level"
  printf '%s\n' "${JVM_OPS:-}"
} > "$args_file"
chmod 600 "$args_file"
cd /root
exec java "@$args_file" -cp '/root/app/api.jar:/root/app/lib/*' org.rknown.backend.api.Main
